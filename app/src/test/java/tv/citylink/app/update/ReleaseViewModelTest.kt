package tv.citylink.app.update

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.data.AppSettings
import tv.citylink.app.testutil.MainDispatcherRule
import java.io.File
import java.io.IOException

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ReleaseViewModelTest {
    @get:Rule val main = MainDispatcherRule(StandardTestDispatcher())
    private var settings = AppSettings()
    private var checks = 0
    private var downloads = 0
    private var installs = 0
    private var offline = false
    private var valid = true
    private var waitForCheck: CompletableDeferred<Unit>? = null
    private var waitForDownload: CompletableDeferred<Unit>? = null
    private var release: Release? = Release("1.0.1", "Новости", 100, "0".repeat(64))

    private val source = object : ReleaseSource {
        override suspend fun latest(): Release? {
            checks++
            waitForCheck?.await()
            if (offline) throw IOException()
            return release
        }
        override suspend fun download(release: Release, progress: (Int) -> Unit) {
            downloads++
            progress(65)
            waitForDownload?.await()
            if (offline) throw IOException()
        }
        override suspend fun verifiedApk(release: Release): File {
            if (!valid) throw IOException()
            return File("update.apk")
        }
    }

    private fun vm() = ReleaseViewModel(source, { settings }) { installs++ }

    @Test fun automaticCheckDownloadsOnceAndOnlyExplicitInstallCanStartInstaller() = runTest(main.dispatcher) {
        val vm = vm()
        vm.checkOnStart()
        vm.checkOnStart()
        vm.checkNow()
        advanceUntilIdle()
        assertEquals(1, checks)
        assertEquals(1, downloads)
        assertEquals(0, installs)
        val ready = vm.state.value as ReleaseState.Offer
        assertTrue(ready.ready && ready.prompt)
        vm.later()
        vm.checkOnStart()
        advanceUntilIdle()
        assertEquals(ready.copy(display = ReleaseState.Display.LATER), vm.state.value)
        vm.showOffer()
        assertEquals(ready, vm.state.value)
        vm.install()
        vm.install()
        advanceUntilIdle()
        assertEquals(1, installs)
        assertEquals(1, downloads)
        assertEquals(ready.copy(display = ReleaseState.Display.LATER), vm.state.value)
    }

    @Test fun manualCheckAndDownloadRemainAvailableWithBothSwitchesOff() = runTest(main.dispatcher) {
        settings = settings.copy(autoCheckUpdates = false, autoDownloadUpdates = false)
        val vm = vm()
        vm.checkOnStart()
        advanceUntilIdle()
        assertEquals(0, checks)
        vm.checkNow()
        advanceUntilIdle()
        assertEquals(1, checks)
        assertEquals(0, downloads)
        val offer = vm.state.value as ReleaseState.Offer
        assertFalse(offer.ready)
        vm.install()
        advanceUntilIdle()
        assertEquals(0, installs)
        vm.download()
        vm.download()
        advanceUntilIdle()
        assertEquals(1, downloads)
        assertEquals(offer.copy(ready = true), vm.state.value)
        assertEquals(0, installs)
    }

    @Test fun respectsChangedDownloadPreferenceWhenRequestFinishes() = runTest(main.dispatcher) {
        waitForCheck = CompletableDeferred()
        val vm = vm()
        vm.checkOnStart()
        advanceUntilIdle()
        settings = settings.copy(autoDownloadUpdates = false)
        waitForCheck!!.complete(Unit)
        advanceUntilIdle()
        assertEquals(0, downloads)
        assertTrue((vm.state.value as ReleaseState.Offer).prompt)
    }

    @Test fun noPromptOnFailureAndManualRetryWorks() = runTest(main.dispatcher) {
        offline = true
        val vm = vm()
        vm.checkOnStart()
        advanceUntilIdle()
        assertFalse((vm.state.value as ReleaseState.Error).fromDialog)
        offline = false
        release = null
        vm.checkNow()
        advanceUntilIdle()
        assertEquals(ReleaseState.Current, vm.state.value)
        assertEquals(0, downloads)
    }

    @Test fun laterWhileViewingBackgroundProgressSuppressesCompletionPrompt() = runTest(main.dispatcher) {
        waitForDownload = CompletableDeferred()
        val vm = vm()
        vm.checkOnStart()
        advanceUntilIdle()
        val background = vm.state.value as ReleaseState.Offer
        assertEquals(65, background.progress)
        assertFalse(background.prompt)
        vm.showOffer()
        assertTrue((vm.state.value as ReleaseState.Offer).prompt)
        vm.later()
        waitForDownload!!.complete(Unit)
        advanceUntilIdle()
        val deferred = vm.state.value as ReleaseState.Offer
        assertTrue(deferred.ready)
        assertFalse(deferred.prompt)
        vm.showOffer()
        assertTrue((vm.state.value as ReleaseState.Offer).prompt)
        assertEquals(1, downloads)
        assertEquals(0, installs)
    }

    @Test fun disablingAutomaticCheckBeforeResponseDoesNotShowOrDownload() = runTest(main.dispatcher) {
        waitForCheck = CompletableDeferred()
        val vm = vm()
        vm.checkOnStart()
        advanceUntilIdle()
        settings = settings.copy(autoCheckUpdates = false)
        waitForCheck!!.complete(Unit)
        advanceUntilIdle()
        assertEquals(ReleaseState.Idle, vm.state.value)
        assertEquals(0, downloads)
    }

    @Test fun failedManualDownloadCanBeRetriedWithoutAutoInstall() = runTest(main.dispatcher) {
        settings = settings.copy(autoDownloadUpdates = false)
        val vm = vm()
        vm.checkOnStart()
        advanceUntilIdle()
        offline = true
        vm.download()
        advanceUntilIdle()
        assertTrue((vm.state.value as ReleaseState.Error).fromDialog)
        offline = false
        vm.checkNow()
        advanceUntilIdle()
        vm.download()
        advanceUntilIdle()
        assertTrue((vm.state.value as ReleaseState.Offer).ready)
        assertEquals(0, installs)
    }

    @Test fun damagedCacheCannotBeInstalled() = runTest(main.dispatcher) {
        val vm = vm()
        vm.checkOnStart()
        advanceUntilIdle()
        valid = false
        vm.install()
        advanceUntilIdle()
        assertEquals(0, installs)
        assertTrue(vm.state.value is ReleaseState.Error)
    }
}
