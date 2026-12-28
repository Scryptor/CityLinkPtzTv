package tv.citylink.app.lists

import tv.citylink.app.data.ImportRow
import tv.citylink.app.data.ListTitle
import tv.citylink.app.data.WatchLists
import tv.citylink.app.data.api.CityLinkApi
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.filmName
import tv.citylink.app.data.getOrNull
import tv.citylink.app.data.runCatchingApi
import tv.citylink.app.local.*

internal class LocalWatchLists(
    private val db: LocalDb,
    private val api: CityLinkApi,
    private val catalog: KareliaClient,
) : WatchListStore(db), WatchLists {
    override suspend fun lookup(row: ImportRow): ListTitle? {
        // Подтверждённые названия, включая локализованное иначе «Avengers: Doomsday».
        val known = marvelTitles.singleOrNull {
            row.year == it.displayYear && row.season == it.season && (row.site == null || row.site == it.site) &&
                filmName(row.title) == filmName(it.title)
        }
        if (known != null) {
            val site = Site.of(known.site) ?: return null
            val card = catalog.video(site, known.sourceId).toCard(site)
            if (known.matches(card) && card.filesCount > 0 &&
                (known.season == null || known.season in seasons(card))) {
                return known.copy(note = row.note.ifBlank { known.note })
            }
        }
        val hit = row.match(search(row.title)) ?: return null
        if (row.season != null && row.season !in seasons(hit)) return null
        return row.linked(hit)
    }

    override suspend fun search(query: String): List<ContentDto> =
        api.search(query.trim(), null).items.filter { it.sourceId > 0 && it.title.isNotBlank() && it.filesCount > 0 }

    override suspend fun seasons(card: ContentDto): List<Int> {
        val site = Site.of(card.sourceSite) ?: return emptyList()
        if (card.isFilm) return emptyList()
        return catalog.filelist(site, card.sourceId).data.filter { season ->
            season.files.any { it.converted && it.convertedUrl.isNotBlank() }
        }.map { it.season }.distinct().sorted()
    }

    /** Не создаём в библиотеке фиктивных карточек. Даже после обновления метаданных сверяем ID. */
    override suspend fun open(item: ListTitle): ContentDto? {
        val site = Site.of(item.site) ?: return null
        val localId = db.read {
            int("SELECT id FROM content WHERE source_site=? AND source_id=?", item.site, item.sourceId)
        }
        fun usable(card: ContentDto) = item.matches(card) && card.seasons.any {
            (item.season == null || it.seasonNum == item.season) && it.episodes.isNotEmpty()
        }
        if (localId != 0) api.content(localId).takeIf(::usable)?.let { return it }
        val direct = runCatchingApi { catalog.video(site, item.sourceId).toCard(site) }.getOrNull()
        val card = direct?.takeIf { it.sourceId == item.sourceId && it.filesCount > 0 && item.matches(it) }
            ?: catalog.search(site, item.title).videos.map { it.toCard(site) }
                .singleOrNull { it.filesCount > 0 && item.matches(it) } ?: return null
        val resolved = api.resolve(card).takeIf(::usable) ?: return null
        relink(item, resolved)
        return resolved
    }
}
