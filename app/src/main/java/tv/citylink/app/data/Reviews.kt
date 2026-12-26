package tv.citylink.app.data

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tv.citylink.app.data.api.dto.ContentDto

data class Review(val id: Long, val author: String, val avatar: String?, val date: String, val text: String)

data class ReviewPage(val items: List<Review>, val next: Long?)
data class ReviewCounts(val count: Int?, val likes: Int?)

interface ReviewSource {
    suspend fun page(site: String, id: Int, before: Long?): ReviewPage
    suspend fun counters(site: String, id: Int): ReviewCounts
}

data class ReviewState(
    val count: Int?,
    val likes: Int?,
    val items: List<Review> = emptyList(),
    val next: Long? = null,
    val loaded: Boolean = items.isNotEmpty(),
    val loading: Boolean = false,
    val error: String? = null,
) {
    val hasMore get() = next != null
}

/** Короткий кеш прочитанных страниц. Не сохраняем тексты пользователей в БД. */
class ReviewRepository(
    private val source: ReviewSource,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private data class Entry(val at: Long, val originalCount: Int?, val state: ReviewState)
    private val cache = LinkedHashMap<Pair<String, Int>, Entry>(16, 0.75f, true)

    fun feed(card: ContentDto): ReviewFeed {
        val key = card.sourceSite to card.sourceId
        val cached = synchronized(cache) { cache[key] }?.takeIf {
            now() - it.at in 0L until 300_000L &&
                (card.commentsCount == null || card.commentsCount == it.originalCount || card.commentsCount == it.state.count)
        }
        val initial = cached?.state?.let { it.copy(likes = card.likesCount ?: it.likes) }
        return ReviewFeed(source, key.first, key.second, initial ?: ReviewState(card.commentsCount, card.likesCount)) {
            if (it.items.size <= 120) synchronized(cache) {
                cache[key] = Entry(now(), card.commentsCount, it)
                if (cache.size > 16) cache.remove(cache.keys.first())
            }
        }
    }
}

/** Живёт в композиции карточки. Запросы принадлежат её coroutine scope, уход отменяет их. */
class ReviewFeed internal constructor(
    private val source: ReviewSource,
    private val site: String,
    private val id: Int,
    initial: ReviewState,
    private val rememberPage: (ReviewState) -> Unit,
) {
    private val mutable = MutableStateFlow(initial)
    val state = mutable.asStateFlow()

    suspend fun preload() = coroutineScope {
        if (state.value.loaded) return@coroutineScope
        // Старая установка может ещё не иметь счётчиков. Их запрос не задерживает список.
        launch(start = CoroutineStart.UNDISPATCHED) { loadMore() }
        val initial = state.value
        if (initial.count == null || initial.likes == null) {
            val counts = runCatchingApi { source.counters(site, id) }.getOrNull() ?: return@coroutineScope
            mutable.update { it.copy(count = it.count ?: counts.count, likes = counts.likes ?: it.likes) }
            val s = state.value
            if (s.loaded && !s.loading && s.error == null) rememberPage(s)
        }
    }

    suspend fun loadMore() {
        val current = state.value
        if (current.loading || (current.loaded && !current.hasMore)) return
        if (!mutable.compareAndSet(current, current.copy(loading = true, error = null))) return
        try {
            when (val result = runCatchingApi { source.page(site, id, current.next) }) {
                is Result.Err -> mutable.update { it.copy(error = result.message) }
                is Result.Ok -> {
                    val page = result.value
                    val items = (current.items + page.items).distinctBy { it.id }
                    // Не зацикливаем пагинацию, даже если источник повторил предыдущую страницу.
                    val next = page.next?.takeIf { cursor ->
                        items.size > current.items.size && (current.next == null || cursor < current.next)
                    }
                    mutable.update {
                        it.copy(items = items, next = next, loaded = true, count = when {
                            next == null -> items.size
                            it.count != null && it.count < items.size -> null
                            else -> it.count
                        })
                    }
                }
            }
        } finally {
            mutable.update { it.copy(loading = false) }
        }
        if (state.value.error == null) rememberPage(state.value)
    }
}
