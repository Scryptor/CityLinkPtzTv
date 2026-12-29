package tv.citylink.app.films

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import tv.citylink.app.ai.FilmProposal
import tv.citylink.app.data.*
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.local.*

private const val DAY = 86_400_000L
private const val CARD_TTL = 15 * 60_000L
private const val CYCLE_TTL = 7 * DAY
private val sequelNumber = Regex("""\s+(?:(?:часть|глава|эпизод|том)\s+)?(?:\d{1,2}|[ivx]{1,5})$""")

/** Источник иногда не проставляет цикл у новых частей. Проверенный справочник имеет приоритет. */
internal class FilmOrderRepository(
    private val catalog: KareliaClient,
    private val store: FilmOrderStore,
    private val db: LocalDb,
    private val propose: suspend (ContentDto, List<ContentDto>, AiModel) -> FilmProposal?,
    private val now: () -> Long = System::currentTimeMillis,
    private val guide: List<FilmCycle> = filmGuide,
) : FilmOrders {
    private val cacheLock = Any()
    private val discovery = Mutex()
    private val recent = LinkedHashMap<Int, Pair<Long, ContentDto>>()
    private val saved by lazy { store.saved().take(80).toMutableList() }

    private fun remember(cards: List<ContentDto>) = synchronized(cacheLock) {
        for (card in cards) {
            if (!valid(card)) continue
            val id = card.ratingKpId.toInt()
            recent.remove(id)
            recent[id] = now() to card
        }
        while (recent.size > 240) recent.remove(recent.keys.first())
    }

    private fun cached(part: FilmPart) = synchronized(cacheLock) {
        recent[part.kp]?.takeIf { (at, card) -> now() - at in 0 until CARD_TTL && part.matches(card) }?.second
    }

    private fun known(): List<FilmCycle> = synchronized(cacheLock) {
        guide + saved.filter { now() - it.time in 0 until CYCLE_TTL }.map { it.cycle }
    }

    private fun persist(cycle: FilmCycle) = synchronized(cacheLock) {
        saved.removeAll { it.cycle.id == cycle.id || now() - it.time !in 0 until CYCLE_TTL }
        saved.add(0, StoredCycle(now(), cycle))
        if (saved.size > 80) saved.removeAt(saved.lastIndex)
        store.save(saved)
    }

    private fun selected(cycle: FilmCycle) = cycle.ordered(store.story(cycle.id))
    private fun lookup(film: ContentDto) = known().firstOrNull { it.part(film) != null }?.let(::selected)

    override suspend fun find(film: ContentDto): FilmOrder? = withContext(Dispatchers.IO) {
        if (!film.isFilm || film.sourceSite != "video") return@withContext null
        lookup(film)
    }

    override suspend fun saveOrder(order: FilmOrder) = withContext(Dispatchers.IO) {
        store.select(order.cycle.id, order.story)
    }

    override suspend fun watched(cycle: FilmCycle): Set<Int> = quietly { db.watchedFilms(cycle.parts) }.orEmpty()

    override suspend fun suggest(query: String, results: List<ContentDto>): FilmSuggestion? = withContext(Dispatchers.IO) {
        val q = filmName(query)
        val films = results.filter { valid(it) }.distinctBy { it.ratingKpId }
        if (q.length < 3 || films.isEmpty()) return@withContext null
        remember(films)
        // Поиск Ситилинка совпадает также по актёрам. Нельзя выбирать цикл просто по первому постеру.
        val matches = known().mapNotNull { cycle ->
            val hits = films.filter { cycle.part(it) != null }
            if (hits.isEmpty()) return@mapNotNull null
            val titles = hits.flatMap { listOf(filmName(it.title), filmName(it.originalTitle)) }
            val names = (cycle.queries + cycle.name).map(::filmName)
            val score = when {
                q in names && (hits.size > 1 || films.count { filmName(it.title) == q } <= 1) -> 3
                q in titles && films.count { filmName(it.title) == q } <= 1 -> 2
                hits.size >= 2 && (titles + names).any { it.startsWith(q) } -> 1
                else -> return@mapNotNull null
            }
            score to FilmSuggestion(hits.first(), selected(cycle))
        }
        val best = matches.maxOfOrNull { it.first }
        if (best != null) return@withContext matches.singleOrNull { it.first == best }?.second
        val matching = films.filter { filmName(it.title).let { name -> name == q || name.startsWith("$q ") } }
        if (matching.size < 2 || matching.all { filmName(it.title) == q }) return@withContext null
        FilmSuggestion(matching.minBy { it.year }, null)
    }

    private suspend fun search(title: String): List<ContentDto> {
        val rows = catalog.search(Site.VIDEO, title).videos.map { it.toCard(Site.VIDEO) }.filter(::valid)
        remember(rows)
        return rows
    }

    /** Одного запроса на название серии обычно хватает. Строка остаётся на месте даже при пропуске. */
    override suspend fun available(cycle: FilmCycle): Set<Int> = withContext(Dispatchers.IO) {
        for (q in cycle.queries) {
            if (cycle.parts.all { cached(it) != null }) break
            quietly { search(q) }
        }
        cycle.parts.filter { cached(it) != null }.mapTo(mutableSetOf()) { it.kp }
    }

    override suspend fun resolve(part: FilmPart): ContentDto? = withContext(Dispatchers.IO) {
        cached(part)?.let { return@withContext it }
        val direct = quietly { catalog.video(Site.VIDEO, part.sourceId).toCard(Site.VIDEO) }
        if (direct != null && direct.sourceId == part.sourceId && valid(direct) && part.matches(direct)) {
            remember(listOf(direct))
            return@withContext direct
        }
        // Старый ID мог исчезнуть или перейти к другому фильму. Не открываем первое совпадение.
        quietly { search(part.title).firstOrNull(part::matches) }
    }

    override suspend fun discover(film: ContentDto, model: AiModel?): FilmOrder? = withContext(Dispatchers.IO) {
        if (!film.isFilm || film.sourceSite != "video" || film.sourceId <= 0) return@withContext null
        discovery.withLock {
            lookup(film)?.let { return@withLock it }
            val info = quietly { catalog.videoInfo(Site.VIDEO, film.sourceId) }
            val card = info?.video?.toCard(Site.VIDEO)?.takeIf { valid(it) && it.sourceId == film.sourceId }
                ?: film.takeIf { valid(it) } ?: return@withLock null
            if (!part(card).matches(film)) return@withLock null
            lookup(card)?.let { return@withLock it }
            val group = info?.moviecycles?.singleOrNull { it.id > 0 && it.title.isNotBlank() }
            if (group == null && model == null) return@withLock null
            val name = group?.title ?: filmName(card.title.substringBefore(':')).replace(sequelNumber, "")
            if (name.length !in 2..100) return@withLock null
            val candidates = (listOf(card) + quietly { search(name) }.orEmpty()).distinctBy { it.ratingKpId }
            var failure: AiReviewError? = null
            val cycle = model?.let {
                val proposal = try {
                    propose(card, candidates, it)
                } catch (e: AiReviewError) {
                    failure = e
                    null
                }
                proposal?.let { verify(it, card, candidates) }
            }
            val result = cycle ?: group?.let { catalogCycle(it, card, candidates) } ?: run {
                failure?.let { throw it }
                return@withLock null
            }
            persist(result)
            selected(result)
        }
    }

    /** Связь «киноцикл» в отдельных карточках надёжнее похожих слов или совпавшего актёра. */
    private suspend fun catalogCycle(group: MovieCycle, anchor: ContentDto, rows: List<ContentDto>): FilmCycle? {
        val prefix = filmName(group.title)
        fun related(card: ContentDto) = filmName(card.title).let { it == prefix || it.startsWith("$prefix ") }
        if (!related(anchor)) return null
        val possible = rows.filter { it.sourceId != anchor.sourceId && related(it) }
        if (possible.size !in 1..15) return null
        val members = mutableListOf(anchor)
        for (row in possible) {
            val info = quietly { catalog.videoInfo(Site.VIDEO, row.sourceId) } ?: return null
            if (!part(row).matches(info.video.toCard(Site.VIDEO))) return null
            // Новая часть с тем же названием может ещё не иметь метки киноцикла.
            // Не кешируем обрезанную серию, иначе кнопка запроса к AI исчезнет.
            if (info.moviecycles.none { it.id > 0 }) return null
            if (info.moviecycles.none { it.id == group.id }) continue
            members.add(row)
        }
        if (members.size < 2 || members.distinctBy { it.year }.size != members.size) return null
        return FilmCycle(
            "cycle-${group.id}", group.title, members.sortedBy { it.year }.map(::part),
            source = OrderSource.CATALOG,
        )
    }

    /** Идентификатор и постер берутся только из каталога. Пропущенную часть перескакивать нельзя. */
    private suspend fun verify(proposal: FilmProposal, anchor: ContentDto, candidates: List<ContentDto>): FilmCycle? {
        val options = candidates.toMutableList()
        if (filmName(proposal.name) != filmName(anchor.title)) options += quietly { search(proposal.name) }.orEmpty()
        val rows = mutableListOf<ContentDto>()
        var extraQueries = 0
        for (movie in proposal.films) {
            if (options.none(movie::matches)) {
                if (++extraQueries > 8) return null
                options += quietly { search(movie.title) }.orEmpty()
            }
            val match = options.filter(movie::matches).distinctBy { it.ratingKpId }.singleOrNull() ?: return null
            rows += match
        }
        if (rows.none { it.ratingKpId == anchor.ratingKpId } ||
            rows.distinctBy { it.ratingKpId }.size != rows.size || rows.distinctBy { it.sourceId }.size != rows.size
        ) return null
        remember(rows)
        return FilmCycle("kp-${rows.first().ratingKpId}", proposal.name, rows.map(::part), proposal.story,
            source = OrderSource.AI)
    }

    private fun valid(card: ContentDto) = card.isFilm && card.sourceSite == "video" && card.sourceId > 0 &&
        (card.ratingKpId.toIntOrNull() ?: 0) > 0 && card.year >= 1888 && card.title.isNotBlank() && card.filesCount > 0

    private fun part(c: ContentDto) = FilmPart(c.ratingKpId.toInt(), c.year, c.title, c.sourceId)

    private suspend fun <T> quietly(block: suspend () -> T): T? = try {
        block()
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        null
    }
}
