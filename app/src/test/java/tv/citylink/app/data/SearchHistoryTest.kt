package tv.citylink.app.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import tv.citylink.app.data.api.dto.ContentDto

class SearchHistoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private val series = ContentDto(
        id = 42, sourceSite = "serial", sourceId = 1001, title = "Маршрут", imageHash = "poster.jpg",
    )

    @Test fun keepsTheResolvedTitleAndOriginalRequestAcrossStoreReaders() = runTest {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) { tmp.root.resolve("search.preferences_pb") }
        SearchHistory(store).record(series, " мар ", "series")

        val record = SearchHistory(store).entries.first().single()
        assertEquals(42, record.contentId)
        assertEquals("Маршрут", record.title)
        assertEquals("poster.jpg", record.imageHash)
        assertEquals("мар", record.query)
        assertEquals("series", record.type)
    }

    @Test fun twoPostersForOneQueryStayDistinctAndReopeningMovesOneToTheFront() = runTest {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) { tmp.root.resolve("search.preferences_pb") }
        val history = SearchHistory(store)
        history.record(series, "мар", "")
        history.record(series.copy(id = 43, sourceId = 1002, title = "Марс"), "мар", "")
        history.record(series.copy(id = 44, sourceSite = "video", title = "Фильм"), "фи", "film")
        history.record(series.copy(id = 45), "марш", "series")

        val list = history.entries.first()
        assertEquals(listOf(45, 44, 43), list.map { it.contentId })
        assertEquals(listOf("марш", "фи", "мар"), list.map { it.query })
    }

    @Test fun evictsOldestAndCanRemoveOneOrAllWithoutTouchingOtherPreferences() = runTest {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) { tmp.root.resolve("search.preferences_pb") }
        val settings = SettingsStore(store, backgroundScope)
        settings.setMono(42, true)
        val history = settings.searchHistory
        (1..7).forEach { history.record(series.copy(id = it, sourceId = it), "мар", "") }
        val list = history.entries.first()
        assertEquals(listOf(7, 6, 5, 4, 3, 2), list.map { it.contentId })
        history.remove(list[2])
        assertEquals(listOf(7, 6, 4, 3, 2), history.entries.first().map { it.contentId })
        history.clear()
        assertTrue(history.entries.first().isEmpty())
        assertTrue(settings.monoFor(42).first())
    }

    @Test fun rejectsDraftsAndUnresolvedCards() = runTest {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) { tmp.root.resolve("search.preferences_pb") }
        val history = SearchHistory(store)
        history.record(series, "", "")
        history.record(series, " м ", "")
        history.record(series.copy(id = 0), "мар", "")
        history.record(series.copy(title = " "), "мар", "")
        assertTrue(history.entries.first().isEmpty())
    }
}
