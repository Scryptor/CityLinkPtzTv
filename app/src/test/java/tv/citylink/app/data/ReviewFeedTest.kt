package tv.citylink.app.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import tv.citylink.app.data.api.dto.ContentDto
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ReviewFeedTest {
    private val card = ContentDto(sourceSite = "serial", sourceId = 43786, commentsCount = 19, likesCount = 111)
    private fun row(id: Long) = Review(id, "User", null, "Дата", "Текст $id")
    private val requests = mutableListOf<Long?>()
    private var respond: suspend (Long?) -> ReviewPage = { ReviewPage(listOf(row(1)), null) }
    private var statsCalls = 0
    private var now = 0L
    private val repo = ReviewRepository(object : ReviewSource {
        override suspend fun page(site: String, id: Int, before: Long?): ReviewPage {
            requests.add(before)
            return respond(before)
        }
        override suspend fun counters(site: String, id: Int): ReviewCounts {
            statsCalls++
            return ReviewCounts(19, 111)
        }
    }) { now }

    @Test fun countersAreImmediateAndCancellationDoesNotCacheAnError() = runTest {
        val gate = CompletableDeferred<ReviewPage>()
        respond = { gate.await() }
        val feed = repo.feed(card)
        val job = launch { feed.preload() }
        runCurrent()
        assertTrue(feed.state.value.loading)
        assertEquals(19, feed.state.value.count)
        assertEquals(111, feed.state.value.likes)
        assertEquals(0, statsCalls)
        feed.loadMore()
        assertEquals(1, requests.size)
        job.cancelAndJoin()
        assertFalse(feed.state.value.loading)
        assertNull(feed.state.value.error)
        gate.complete(ReviewPage(listOf(row(1)), null))
        repo.feed(card).preload()
        assertEquals(2, requests.size)
    }

    @Test fun olderCardGetsCountersAndCacheIsBoundToSiteAndTime() = runTest {
        val old = card.copy(commentsCount = null, likesCount = null)
        val feed = repo.feed(old)
        feed.preload()
        assertEquals(1, feed.state.value.count)
        assertEquals(111, feed.state.value.likes)
        assertEquals(1, statsCalls)
        repo.feed(old).preload()
        assertEquals(1, requests.size)
        repo.feed(card.copy(sourceSite = "video")).preload()
        now += 301000
        repo.feed(old).preload()
        assertEquals(3, requests.size)
    }

    @Test fun failureKeepsEarlierRowsRetryUsesSameCursorThenDeduplicates() = runTest {
        val feed = repo.feed(card)
        respond = { ReviewPage(listOf(row(1), row(2)), 700L) }
        feed.preload()
        respond = { throw IOException() }
        feed.loadMore()
        assertNotNull(feed.state.value.error)
        assertEquals(2, feed.state.value.items.size)
        respond = { ReviewPage(listOf(row(2), row(3)), null) }
        feed.loadMore()
        feed.loadMore()
        assertEquals(listOf(null, 700L, 700L), requests)
        assertNull(feed.state.value.error)
        assertEquals(listOf(1L, 2L, 3L), feed.state.value.items.map { it.id })
        assertEquals(3, feed.state.value.count)
    }

    @Test fun emptyPageCachesLateLikesAndDoesNotRequestAnotherPage() = runTest {
        val old = card.copy(commentsCount = null, likesCount = null)
        respond = { ReviewPage(emptyList(), null) }
        val feed = repo.feed(old)
        feed.preload()
        feed.loadMore()
        assertEquals(1, requests.size)
        val again = repo.feed(old)
        again.preload()
        assertEquals(0, again.state.value.count)
        assertEquals(111, again.state.value.likes)
        assertEquals(1, requests.size)
    }

    @Test fun repeatedPageStopsAndInitialErrorCanBeRetried() = runTest {
        val feed = repo.feed(card)
        respond = { throw IOException() }
        feed.preload()
        assertNotNull(feed.state.value.error)
        respond = { ReviewPage(listOf(row(1)), 10L) }
        feed.loadMore()
        feed.loadMore()
        feed.loadMore()
        assertEquals(listOf(null, null, 10L), requests)
        assertEquals(1, feed.state.value.items.size)
        assertFalse(feed.state.value.hasMore)
    }
}
