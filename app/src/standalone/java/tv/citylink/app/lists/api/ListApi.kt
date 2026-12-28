package tv.citylink.app.lists.api

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okio.ByteString.Companion.encodeUtf8
import tv.citylink.app.data.*
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.lists.*
import tv.citylink.app.local.*

internal data class ListRequest(
    val method: String, val target: String, val body: String = "", val ifMatch: String? = null,
)

internal data class ListResponse(val status: Int, val body: String, val etag: String? = null) {
    companion object {
        fun error(status: Int, message: String) = ListResponse(status,
            buildJsonObject { put("error", message) }.toString())
    }
}

internal class ListProblem(val status: Int, val reason: String) : Exception(reason)

private fun invalid(reason: String): Nothing = throw ListProblem(400, reason)
private fun missing(): Nothing = throw ListProblem(404, "Список, пункт или адрес не найден")
private fun conflict(reason: String): Nothing = throw ListProblem(409, reason)

@Serializable
private data class EditList(val name: String? = null, val changes: List<Change> = emptyList())

@Serializable
private sealed interface Change {
    @Serializable @SerialName("add")
    data class Add(
        val site: String, val sourceId: Int, val season: Int? = null, val position: Int? = null,
        val note: String = "", val kp: String? = null,
    ) : Change
    @Serializable @SerialName("move")
    data class Move(val entryId: Int, val position: Int) : Change
    @Serializable @SerialName("remove")
    data class Remove(val entryId: Int) : Change
    @Serializable @SerialName("note")
    data class Note(val entryId: Int, val note: String) : Change
    @Serializable @SerialName("watched")
    data class Watched(val entryId: Int, val watched: Boolean?) : Change
}

private const val MAX_CHANGES = 100
private val codec = Json { classDiscriminator = "op" }

private fun JsonObjectBuilder.summary(list: WatchList) {
    put("id", list.id)
    put("name", list.name)
    put("count", list.entries.size)
    put("completed", list.completed)
    put("resumeId", list.resume?.id)
    put("lastId", list.lastId)
}

private fun JsonObjectBuilder.title(item: ListTitle) {
    put("site", item.site)
    put("sourceId", item.sourceId)
    put("kp", item.kp)
    put("title", item.title)
    put("year", item.year)
}

private fun WatchList.response(status: Int = 200): ListResponse {
    val body = buildJsonObject {
        summary(this@response)
        putJsonArray("entries") {
            entries.forEachIndexed { i, row ->
                addJsonObject {
                    put("id", row.id)
                    put("position", i + 1)
                    title(row.item)
                    put("season", row.item.season)
                    put("displayYear", row.item.displayYear)
                    put("note", row.item.note)
                    put("watched", row.done)
                }
            }
        }
    }.toString()
    return ListResponse(status, body, "\"" + body.encodeUtf8().sha256().hex() + "\"")
}

private fun Tx.current(id: Int) = readWatchLists(id).singleOrNull() ?: missing()

private fun WatchList.checkVersion(etag: String?) {
    if (etag == null) throw ListProblem(428, "Нужен If-Match из ответа на GET списка")
    if (etag != response().etag) throw ListProblem(412, "Список изменился. Сначала прочитайте его заново")
}

private fun String.id(): Int = toIntOrNull()?.takeIf { it > 0 } ?: invalid("Нужен положительный ID")
private fun String.site() = Site.of(this) ?: invalid("Неизвестный раздел каталога")
private fun String.note(): String {
    if (length > MAX_NOTE_LENGTH || '\u0000' in this) invalid("Некорректная заметка")
    return trim()
}

/** Доступ только к подборкам и каталогу. В JSON не передаются потоки, настройки и ключи устройства. */
internal class ListApi(
    private val db: LocalDb,
    private val lists: WatchLists,
    private val catalog: KareliaClient,
    private val changed: () -> Unit,
) {
    suspend fun handle(request: ListRequest): ListResponse = try {
        route(request)
    } catch (e: CancellationException) {
        throw e
    } catch (e: ListProblem) {
        ListResponse.error(e.status, e.reason)
    } catch (_: IOException) {
        ListResponse.error(502, "Каталог временно недоступен")
    } catch (_: retrofit2.HttpException) {
        ListResponse.error(502, "Каталог временно недоступен")
    } catch (_: Exception) {
        ListResponse.error(500, "Не удалось выполнить запрос")
    }

    private suspend fun route(r: ListRequest): ListResponse {
        val root = "/api/v1/"
        if (r.method == "GET" && (r.target == root || r.target == root.dropLast(1))) {
            val info = buildJsonObject {
                put("app", "CityLinkTV Local")
                put("version", 1)
                put("lists", "${root}lists")
                put("search", "${root}search?q={title}")
                put("catalog", "${root}catalog/{site}/{sourceId}")
                put("episodes", "${root}lists/{id}/entries/{entryId}/episodes")
                put("writeHeader", "X-CityLink: lists")
                put("edit", "PATCH ${root}lists/{id}")
                put("precondition", "If-Match")
                put("maxChanges", MAX_CHANGES)
                putJsonArray("operations") {
                    listOf("add", "move", "note", "watched", "remove").forEach { add(it) }
                }
            }
            return ListResponse(200, info.toString())
        }
        if (!r.target.startsWith(root)) missing()
        val path = r.target.substringBefore('?').removePrefix(root).split('/')
        if ('?' in r.target && path != listOf("search")) invalid("Неизвестный параметр")
        if (r.method == "GET") {
            val result = when {
                path == listOf("lists") -> buildJsonObject {
                    val all = lists.lists()
                    putJsonArray("lists") { all.forEach { addJsonObject { summary(it) } } }
                }
                path == listOf("search") -> search(r.target)
                path.size == 3 && path[0] == "catalog" -> details(path[1].site(), path[2].id())
                path.size == 5 && path[0] == "lists" && path[2] == "entries" && path[4] == "episodes" ->
                    episodes(path[1].id(), path[3].id())
                path.size == 2 && path[0] == "lists" -> return db.read { current(path[1].id()).response() }
                else -> missing()
            }
            return ListResponse(200, result.toString())
        }
        if (path.first() != "lists" || path.size !in 1..2) missing()
        val id = path.getOrNull(1)?.id()
        val response = when {
            r.method == "POST" && id == null -> edit(null, r)
            r.method == "PATCH" && id != null -> edit(id, r)
            r.method == "DELETE" && id != null -> db.write {
                current(id).checkVersion(r.ifMatch)
                exec("DELETE FROM watch_lists WHERE id=?", id)
                ListResponse(200, """{"deleted":$id}""")
            }
            else -> throw ListProblem(405, "Неподдерживаемый метод")
        }
        changed()
        return response
    }

    private suspend fun search(target: String): JsonObject {
        val url = "http://localhost$target".toHttpUrlOrNull() ?: invalid("Некорректный запрос")
        if (url.querySize != url.queryParameterNames.size ||
            url.queryParameterNames.any { it !in setOf("q", "site", "page") }) invalid("Проверьте параметры поиска")
        val q = url.queryParameter("q")?.trim().orEmpty()
        if (q.length !in 2..160) invalid("Нужно от 2 до 160 символов для поиска")
        val page = url.queryParameter("page")?.id() ?: 1
        if (page > 100) invalid("Слишком большой номер страницы")
        val sites = url.queryParameter("site")?.let { listOf(it.site()) } ?: Site.entries
        val found = lists.search(q, sites.associate { it.key to page })
        return buildJsonObject {
            putJsonArray("items") {
                found.items.forEach { card ->
                    addJsonObject {
                        title(card.listTitle())
                        put("originalTitle", card.originalTitle)
                    }
                }
            }
            putJsonObject("next") { found.next.forEach { (key, value) -> put(key, value) } }
        }
    }

    private suspend fun card(site: Site, id: Int): ContentDto {
        val card = catalog.video(site, id).toCard(site)
        if (card.sourceId != id || card.filesCount <= 0 || card.title.isBlank()) {
            throw ListProblem(422, "Нет доступной карточки ${site.key}/$id")
        }
        return card
    }

    private suspend fun details(site: Site, id: Int): JsonObject {
        val card = card(site, id)
        val seasons = lists.seasons(card)
        return buildJsonObject {
            title(card.listTitle())
            put("originalTitle", card.originalTitle)
            putJsonArray("seasons") { seasons.forEach { add(it) } }
        }
    }

    private suspend fun episodes(listId: Int, entryId: Int): JsonObject {
        val item = db.read { current(listId).entries.singleOrNull { it.id == entryId }?.item } ?: missing()
        if (item.site == "video") invalid("У фильма нет серий")
        val data = lists.open(item)?.let(item::episodesForList) ?: throw ListProblem(422, "Серии недоступны")
        return buildJsonObject {
            put("entryId", entryId)
            putJsonArray("episodes") {
                data.items.forEachIndexed { index, ep ->
                    addJsonObject {
                        put("season", ep.season)
                        put("number", ep.number)
                        put("watched", ep.watched)
                        put("positionSec", ep.positionSec)
                        put("durationSec", ep.durationSec)
                        put("resume", index == data.resumeIndex)
                    }
                }
            }
        }
    }

    private suspend fun resolve(add: Change.Add): ListTitle {
        val site = add.site.site()
        if (add.sourceId <= 0 || (add.season ?: 0) < 0) invalid("Проверьте ID и сезон")
        val note = add.note.note()
        val card = card(site, add.sourceId)
        if (add.kp != null && add.kp != card.ratingKpId) conflict("Не совпадает ID Кинопоиска")
        if (add.season != null && add.season !in lists.seasons(card)) {
            throw ListProblem(422, "Нет такого сезона у «${card.title}»")
        }
        val item = card.listTitle(add.season)
        val known = marvelTitles.firstOrNull { it.key == item.key && it.matches(card) }
        return (known ?: item).copy(note = note)
    }

    private suspend fun edit(id: Int?, request: ListRequest): ListResponse {
        val update = try {
            codec.decodeFromString(EditList.serializer(), request.body)
        } catch (_: IllegalArgumentException) {
            invalid("Проверьте JSON и поля изменений")
        }
        val name = update.name?.trim()
        if (name != null && (name.length !in 1..MAX_LIST_NAME || name.any { it.isISOControl() })) invalid("Проверьте название списка")
        if (name == null && (id == null || update.changes.isEmpty())) invalid("Нужно название или изменения")
        if (update.changes.size > MAX_CHANGES) invalid("Не больше $MAX_CHANGES изменений за один запрос")
        if (id == null && update.changes.any { it !is Change.Add }) invalid("Новый список принимает только добавления")
        // Сеть вне транзакции. Проверяем версию и до запросов, и после них под блокировкой SQLite.
        if (id != null) db.read { current(id).checkVersion(request.ifMatch) }
        val additions = update.changes.filterIsInstance<Change.Add>()
        if (additions.distinctBy { Triple(it.site, it.sourceId, it.season) }.size != additions.size) {
            conflict("Один и тот же пункт добавлен дважды")
        }
        val resolved = additions.associateWith { resolve(it) }
        val context = currentCoroutineContext()
        return db.write {
            context.ensureActive()
            val listId = id ?: insertList(requireNotNull(name))
            val before = current(listId)
            if (id != null) before.checkVersion(request.ifMatch)
            if (name != null) {
                if (int("SELECT count(*) FROM watch_lists WHERE name=? AND id<>?", name, listId) != 0) {
                    conflict("Список с таким названием уже есть")
                }
                if (id != null) exec("UPDATE watch_lists SET name=? WHERE id=?", name, listId)
            }
            val order = before.entries.map { it.id }.toMutableList()
            fun checkEntry(entryId: Int) { if (entryId !in order) missing() }
            fun putAt(entryId: Int, position: Int) {
                if (position !in 1..order.size + 1) invalid("Нет позиции $position")
                order.add(position - 1, entryId)
            }
            for (action in update.changes) {
                when (action) {
                    is Change.Add -> {
                        if (order.size >= 500) conflict("Не больше 500 пунктов в списке")
                        val title = resolved.getValue(action)
                        val added = insertTitle(listId, order.size, title) ?: conflict("Уже в списке «${title.label}»")
                        putAt(added, action.position ?: order.size + 1)
                    }
                    is Change.Move -> {
                        if (!order.remove(action.entryId)) missing()
                        putAt(action.entryId, action.position)
                    }
                    is Change.Remove -> {
                        if (!order.remove(action.entryId)) missing()
                        exec("UPDATE watch_lists SET last_item=NULL WHERE id=? AND last_item=?", listId, action.entryId)
                        exec("DELETE FROM watch_items WHERE id=? AND list_id=?", action.entryId, listId)
                    }
                    is Change.Note -> {
                        checkEntry(action.entryId)
                        exec("UPDATE watch_items SET note=? WHERE id=? AND list_id=?", action.note.note(), action.entryId, listId)
                    }
                    is Change.Watched -> {
                        checkEntry(action.entryId)
                        exec("UPDATE watch_items SET manual=? WHERE id=? AND list_id=?", action.watched, action.entryId, listId)
                    }
                }
            }
            if (order != before.entries.map { it.id }) setOrder(listId, order)
            current(listId).response(if (id == null) 201 else 200)
        }
    }
}
