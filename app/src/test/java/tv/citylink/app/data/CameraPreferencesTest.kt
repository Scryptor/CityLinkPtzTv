package tv.citylink.app.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class CameraPreferencesTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun store(scope: CoroutineScope) = PreferenceDataStoreFactory.create(scope = scope) {
        tmp.root.resolve("settings.preferences_pb")
    }

    @Test fun concurrentFirstLaunchCreatesOneId() = runTest {
        val ds = store(backgroundScope)
        val ids = List(12) { async { CameraPreferences(ds).getOrCreateId() } }.awaitAll()
        val id = ids.distinct().single()
        assertTrue(id.matches(Regex("([0-9A-F]{2}:){5}[0-9A-F]{2}")))
        assertEquals(2, id.take(2).toInt(16) and 3)
    }

    @Test fun restartKeepsIdAndRotationChangesOnlyId() = runTest {
        val job = SupervisorJob()
        val ds = store(CoroutineScope(coroutineContext + job))
        val prefs = CameraPreferences(ds)
        val first = prefs.getOrCreateId()
        prefs.toggleFavorite("17")
        prefs.setLast("17")
        prefs.setSound(false)
        val old = prefs.options.first()
        job.cancelAndJoin()
        val reopened = CameraPreferences(store(backgroundScope))
        assertEquals(first, reopened.getOrCreateId())
        assertEquals(old, reopened.options.first())
        val next = reopened.regenerateId()
        assertNotEquals(first, next)
        assertEquals(next, reopened.getOrCreateId())
        assertEquals(old.copy(installationId = next), reopened.options.first())
        assertEquals(setOf("17"), old.favorites)
        assertEquals("17", old.lastId)
        assertFalse(old.sound)
    }

    @Test fun failedWriteKeepsPreviousId() = runTest {
        val ds = store(backgroundScope)
        val prefs = CameraPreferences(ds)
        val before = prefs.getOrCreateId()
        val broken = object : DataStore<Preferences> by ds {
            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
                transform(ds.data.first())
                throw IOException("write failed")
            }
        }
        try {
            CameraPreferences(broken).regenerateId()
            fail("failed write must not be reported as a successful rotation")
        } catch (_: IOException) {
            assertEquals(before, prefs.options.first().installationId)
        }
    }

    @Test fun emptyOrAllZeroIdIsNeverReused() = runTest {
        val ds = store(backgroundScope)
        val prefs = CameraPreferences(ds)
        for (invalid in listOf("", "00:00:00:00:00:00")) {
            ds.edit { it[stringPreferencesKey("cameras.installation")] = invalid }
            val fresh = prefs.getOrCreateId()
            assertNotEquals(invalid, fresh)
            assertEquals(2, fresh.take(2).toInt(16) and 3)
            assertEquals(fresh, prefs.getOrCreateId())
        }
    }
}
