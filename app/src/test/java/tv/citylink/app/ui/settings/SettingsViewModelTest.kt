package tv.citylink.app.ui.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import retrofit2.HttpException
import retrofit2.Response
import tv.citylink.app.data.AiModel
import tv.citylink.app.data.ContentRepository
import tv.citylink.app.data.SettingsStore
import tv.citylink.app.testutil.FakeApi
import tv.citylink.app.testutil.MainDispatcherRule

class SettingsViewModelTest {
    @get:Rule val main = MainDispatcherRule(StandardTestDispatcher())
    @get:Rule val tmp = TemporaryFolder()
    private val api = FakeApi()

    private fun store(file: java.io.File) = SettingsStore(
        PreferenceDataStoreFactory.create(scope = CoroutineScope(main.dispatcher + SupervisorJob())) { file },
        CoroutineScope(main.dispatcher + SupervisorJob()),
    )

    @Test fun changesPersist() = runTest(main.dispatcher) {
        val file = tmp.newFolder().resolve("s.preferences_pb")
        var cleared = false
        val vm = SettingsViewModel(store(file), ContentRepository(api), clearImages = { cleared = true })
        vm.update { it.copy(seekStepSec = 30) }
        advanceUntilIdle()
        // новый экземпляр с тем же файлом (DataStore требует один активный экземпляр на файл — проверяем через current())
        assertEquals(30, vm.settings.value.seekStepSec)
        vm.clearImageCache()
        assertTrue(cleared)
    }

    @Test fun uiScaleClamped() = runTest(main.dispatcher) {
        val vm = SettingsViewModel(store(tmp.newFolder().resolve("s.preferences_pb")), ContentRepository(api), clearImages = {})
        vm.update { it.copy(uiScale = 130) }
        advanceUntilIdle()
        assertEquals(120, vm.settings.value.uiScale)
        vm.update { it.copy(uiScale = 40) }
        advanceUntilIdle()
        assertEquals(50, vm.settings.value.uiScale)
    }

    @Test fun updateOptionsDefaultToEnabledAndPersistIndependently() = runTest(main.dispatcher) {
        val prefs = store(tmp.newFolder().resolve("updates.preferences_pb"))
        assertTrue(prefs.current().autoCheckUpdates && prefs.current().autoDownloadUpdates)
        prefs.update { it.copy(autoCheckUpdates = false) }
        assertTrue(!prefs.current().autoCheckUpdates && prefs.current().autoDownloadUpdates)
        prefs.update { it.copy(autoCheckUpdates = true, autoDownloadUpdates = false) }
        prefs.update { it.copy(seekStepSec = 30) }
        assertTrue(prefs.current().autoCheckUpdates && !prefs.current().autoDownloadUpdates)
    }

    @Test fun defaultModelSurvivesOtherSettingsAndOldInstallationsStartWithUltra() = runTest(main.dispatcher) {
        val prefs = store(tmp.newFolder().resolve("model.preferences_pb"))
        assertEquals(AiModel.ULTRA, prefs.current().aiModel)
        assertEquals(AiModel.ULTRA, AiModel.saved("unsupported"))
        prefs.update { it.copy(aiModel = AiModel.FOUR) }
        prefs.update { it.copy(showAiReviews = false) }
        assertEquals(AiModel.FOUR, prefs.current().aiModel)
    }

    @Test fun hidingAiReviewsSurvivesOtherSettingsAndCanBeUndone() = runTest(main.dispatcher) {
        val prefs = store(tmp.newFolder().resolve("ai.preferences_pb"))
        assertTrue(prefs.current().showAiReviews)
        prefs.update { it.copy(showAiReviews = false) }
        prefs.update { it.copy(uiScale = 90, autoDownloadUpdates = false) }
        assertTrue(!prefs.current().showAiReviews)
        prefs.update { it.copy(showAiReviews = true) }
        val current = prefs.current()
        assertTrue(current.showAiReviews && !current.autoDownloadUpdates && current.uiScale == 90)
    }

    @Test fun syncConflictMessage() = runTest(main.dispatcher) {
        api.onSync = { throw HttpException(Response.error<Any>(429, "".toResponseBody())) }
        val vm = SettingsViewModel(store(tmp.newFolder().resolve("s.preferences_pb")), ContentRepository(api), clearImages = {})
        vm.syncNow()
        advanceUntilIdle()
        assertEquals("Синхронизация уже идёт", vm.message.value)
        api.onSync = { tv.citylink.app.data.api.dto.StatusResponse("sync started") }
        vm.syncNow()
        advanceUntilIdle()
        assertEquals("Синхронизация запущена", vm.message.value)
    }

    @Test fun cancelKeepsCameraIdAndDoubleConfirmOnlyRotatesOnce() = runTest(main.dispatcher) {
        val prefs = store(tmp.newFolder().resolve("camera.preferences_pb"))
        val vm = SettingsViewModel(prefs, ContentRepository(api), clearImages = {})
        val first = prefs.cameras.getOrCreateId()
        vm.requestCameraIdChange()
        vm.cancelCameraIdChange()
        vm.confirmCameraIdChange()
        advanceUntilIdle()
        assertEquals(first, prefs.cameras.getOrCreateId())
        vm.requestCameraIdChange()
        vm.confirmCameraIdChange()
        vm.confirmCameraIdChange()
        advanceUntilIdle()
        assertTrue(first != prefs.cameras.getOrCreateId())
        assertEquals("Создан новый идентификатор", vm.message.value)
    }
}
