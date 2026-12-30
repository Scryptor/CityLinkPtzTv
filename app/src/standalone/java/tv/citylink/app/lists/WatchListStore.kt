package tv.citylink.app.lists

import tv.citylink.app.data.ListTitle
import tv.citylink.app.data.WatchEntry
import tv.citylink.app.data.WatchList
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.local.LocalDb
import tv.citylink.app.local.Site
import tv.citylink.app.local.Tx

internal fun Tx.insertList(name: String): Int {
    require(name.isNotBlank())
    return int("INSERT INTO watch_lists(name) VALUES(?) RETURNING id", name.trim())
}

internal fun Tx.insertTitle(listId: Int, position: Int, t: ListTitle): Int? {
    require(t.sourceId > 0 && Site.of(t.site) != null && t.title.isNotBlank() && (t.season ?: 0) >= 0)
    return long(
        """INSERT INTO watch_items(list_id,position,source_site,source_id,title,year,kp,season,display_year,note)
           VALUES(?,?,?,?,?,?,?,?,?,?)
           ON CONFLICT(list_id,source_site,source_id,season) DO NOTHING RETURNING id""",
        listId, position, t.site, t.sourceId, t.title, t.year, t.kp, t.season ?: -1, t.displayYear, t.note,
    )?.toInt()
}

internal fun Tx.appendTitles(listId: Int, titles: List<ListTitle>): Int {
    val start = int("SELECT COALESCE(MAX(position),-1)+1 FROM watch_items WHERE list_id=?", listId)
    var pos = start
    for (t in titles) if (insertTitle(listId, pos, t) != null) pos++
    return pos - start
}

internal fun Tx.setOrder(listId: Int, ids: List<Int>) {
    ids.forEachIndexed { index, id ->
        exec("UPDATE watch_items SET position=? WHERE list_id=? AND id=? AND position<>?", index, listId, id, index)
    }
}

/** Отдельная отметка пункта приоритетнее общей истории. В сериале достаточно одной озвучки каждой серии. */
internal fun Tx.readWatchLists(listId: Int? = null): List<WatchList> {
    val items = mutableMapOf<Int, MutableList<WatchEntry>>()
    query(
        """SELECT i.list_id,i.id,i.source_site,i.source_id,i.title,i.year,i.kp,i.season,i.display_year,i.note,
            COALESCE(i.manual, CASE
                WHEN c.id IS NULL THEN 0
                WHEN i.season=-1 AND l.status='completed' AND (l.manual OR c.content_type='film') THEN 1
                WHEN c.content_type='film' THEN EXISTS(SELECT 1 FROM episodes_watched w WHERE w.content_id=c.id)
                ELSE EXISTS(SELECT 1 FROM episodes e WHERE e.content_id=c.id AND (i.season=-1 OR i.season=e.season_num))
                  AND NOT EXISTS(
                    SELECT 1 FROM episodes e JOIN seasons s ON s.id=e.season_id
                    LEFT JOIN episodes_watched w ON w.content_id=c.id AND w.episode_id=e.id
                    WHERE e.content_id=c.id AND (i.season=-1 OR i.season=e.season_num)
                      AND (i.season!=-1 OR e.season_num!=0 OR NOT EXISTS(
                        SELECT 1 FROM episodes regular WHERE regular.content_id=c.id AND regular.season_num>0))
                    GROUP BY e.season_num,e.folder_index,e.episode_num,CASE
                        WHEN e.episode_num=0 OR (e.season_num=0 AND COALESCE(NULLIF(e.folder_title,''),s.title)='Дополнительно'
                             AND e.episode_num BETWEEN 1900 AND 2100) THEN e.id ELSE 0 END
                    HAVING COUNT(w.episode_id)=0)
                END), c.image_hash
           FROM watch_items i LEFT JOIN content c ON c.source_site=i.source_site AND c.source_id=i.source_id
             AND (c.year=0 OR i.year=0 OR c.year=i.year)
             AND (c.rating_kp_id IN ('','0') OR i.kp='' OR c.rating_kp_id=i.kp)
           LEFT JOIN user_library l ON l.content_id=c.id
           WHERE (?1 IS NULL OR i.list_id=?1)
           ORDER BY i.list_id,i.position""", listId,
    ) { r ->
        val t = ListTitle(r.str(2),r.int(3),r.str(4),r.int(5),r.str(6),
            r.int(7).takeIf { it >= 0 },r.int(8),r.str(9))
        items.getOrPut(r.int(0)) { ArrayList() }.add(WatchEntry(r.int(1), t, r.bool(10), r.str(11)))
    }
    return query("SELECT id,name,last_item FROM watch_lists WHERE (?1 IS NULL OR id=?1) ORDER BY id", listId) { r ->
        WatchList(r.int(0), r.str(1), items[r.int(0)].orEmpty(), r.intOrNull(2))
    }
}

internal open class WatchListStore(private val db: LocalDb) {
    suspend fun lists(): List<WatchList> = db.read { readWatchLists() }

    /** При смене адреса в каталоге оставляем запись на месте вместе с заметкой и отметкой. */
    internal suspend fun relink(previous: ListTitle, card: ContentDto) {
        if (previous.sourceId == card.sourceId || !previous.matches(card)) return
        db.write {
            exec(
                """UPDATE OR IGNORE watch_items SET source_id=?
                   WHERE source_site=? AND source_id=? AND kp=? AND year=?""",
                card.sourceId, previous.site, previous.sourceId, previous.kp, previous.year,
            )
        }
    }

    suspend fun create(name: String, titles: List<ListTitle>): Int = db.write {
        insertList(name).also { appendTitles(it, titles) }
    }

    suspend fun add(id: Int, titles: List<ListTitle>) = db.write { appendTitles(id, titles) }
    suspend fun rename(id: Int, name: String) = db.write {
        require(name.isNotBlank())
        exec("UPDATE watch_lists SET name=? WHERE id=?", name.trim(), id)
    }

    suspend fun delete(id: Int) = db.write { exec("DELETE FROM watch_lists WHERE id=?", id) }

    suspend fun move(entryId: Int, to: Int) = db.write {
        val list = int("SELECT list_id FROM watch_items WHERE id=?", entryId)
        val ids = query("SELECT id FROM watch_items WHERE list_id=? ORDER BY position", list) { it.int(0) }.toMutableList()
        if (to !in ids.indices || !ids.remove(entryId)) return@write
        ids.add(to, entryId)
        setOrder(list, ids)
    }

    suspend fun note(entryId: Int, text: String) = db.write {
        exec("UPDATE watch_items SET note=? WHERE id=?", text.trim(), entryId)
    }

    suspend fun start(entryId: Int) = db.write {
        exec("UPDATE watch_lists SET last_item=?1 WHERE id=(SELECT list_id FROM watch_items WHERE id=?1)", entryId)
    }

    /** «Снять отметку» оставляет пункт на пересмотр до следующего досмотра из этого списка. */
    suspend fun finish(entryId: Int) = db.write {
        exec("UPDATE watch_items SET manual=NULL WHERE id=? AND manual=0", entryId)
    }

    suspend fun resetSeason(contentId: Int, season: Int) = db.write {
        exec(
            """DELETE FROM watch_progress WHERE content_id=?1 AND completed=0 AND episode_id IN
               (SELECT id FROM episodes WHERE content_id=?1 AND season_num=?2)""",
            contentId, season,
        )
    }

    suspend fun setWatched(entryId: Int, done: Boolean) = db.write {
        exec("UPDATE watch_items SET manual=? WHERE id=?", done, entryId)
    }

    suspend fun remove(entryId: Int) = db.write {
        exec("UPDATE watch_lists SET last_item=NULL WHERE last_item=?", entryId)
        exec("DELETE FROM watch_items WHERE id=?", entryId)
    }
}
