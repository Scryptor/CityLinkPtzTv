package tv.citylink.app.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun filmMinutesUseDefaultsAndPersistIndependently() = runTest {
        val data = PreferenceDataStoreFactory.create(scope = backgroundScope) { tmp.root.resolve("settings.preferences_pb") }
        val store = SettingsStore(data, backgroundScope)
        assertEquals(5, store.current().filmAutoMinutes)
        assertEquals(14, store.current().filmPromptMinutes)

        store.update { it.copy(filmAutoMinutes = 0) }
        assertEquals(14, store.current().filmPromptMinutes)
        store.update { it.copy(filmPromptMinutes = 1) }
        store.update { it.copy(seekStepSec = 30) }
        val saved = SettingsStore(data, backgroundScope).current()
        assertEquals(0, saved.filmAutoMinutes)
        assertEquals(1, saved.filmPromptMinutes)

        store.update { it.copy(filmPromptMinutes = 0) }
        store.update { it.copy(filmAutoMinutes = 30) }
        assertEquals(30, store.current().filmAutoMinutes)
        assertEquals(0, store.current().filmPromptMinutes)
    }

    @Test fun invalidFilmMinutesStayInRangeAndAutomaticCompletionTakesPriority() = runTest {
        val data = PreferenceDataStoreFactory.create(scope = backgroundScope) { tmp.root.resolve("settings.preferences_pb") }
        val store = SettingsStore(data, backgroundScope)
        store.update { it.copy(filmAutoMinutes = -1, filmPromptMinutes = 31) }
        assertEquals(0, store.current().filmAutoMinutes)
        assertEquals(30, store.current().filmPromptMinutes)

        store.update { it.copy(filmAutoMinutes = 10, filmPromptMinutes = 10) }
        assertEquals(10, store.current().filmAutoMinutes)
        assertEquals(0, store.current().filmPromptMinutes)
    }
}
