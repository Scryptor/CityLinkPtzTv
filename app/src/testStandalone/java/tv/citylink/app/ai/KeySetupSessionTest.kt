package tv.citylink.app.ai

import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import tv.citylink.app.data.AiKeyPhase.*
import tv.citylink.app.data.AiKeyPhase
import tv.citylink.app.data.AiModel
import tv.citylink.app.data.AiReviewError
import tv.citylink.app.lists.api.KeyHttpServer
import tv.citylink.app.lists.api.ListNetwork

class KeySetupSessionTest {
    @Test fun neverAcceptsRawCredentialsOrServesSecrets() = runBlocking {
        val session = KeySetupSession(AiModel.ULTRA, { _, _ -> fail() }, { _, _ -> fail() })
        val hello = session.submit("""{"hello":true}""").json
        assertTrue("recipient" in hello)
        assertFalse(session.secret in hello)
        assertTrue(Regex("[0-9]{6}").matches(session.code))
        for (bad in listOf("", "{}", """{"key":"example-key"}""", """{"jwe":"invalid"}""", """{"jwe":"..abc.xyz."}""")) {
            val reply = session.submit(bad)
            assertFalse(reply.finish)
            assertTrue("error" in reply.json)
            assertFalse("example-key" in reply.json)
        }
        assertFalse(session.saved)
    }

    @Test fun qrUsesSelectedCloudModel() = fromBrowser("phone", AiModel.FOUR)
    @Test fun desktopUsesDisplayedCode() = fromBrowser("desktop", AiModel.ULTRA)
    @Test fun fiveIncorrectAttemptsCloseListener() = fromBrowser("blocked", AiModel.ULTRA)

    private fun fromBrowser(mode: String, model: AiModel) = runBlocking<Unit> {
        assumeTrue("Requires Node 22+ on PATH", runCatching {
            val version = ProcessBuilder("node", "-p", "process.versions.node").start()
            version.inputStream.bufferedReader().readLine().substringBefore('.').toInt() >= 22
        }.getOrDefault(false))
        val keys = mutableListOf<String>()
        val progress = mutableListOf<AiKeyPhase>()
        val session = KeySetupSession(model, { key, selected ->
            assertEquals(model, selected)
            keys.add(key)
            if (key.startsWith("bad")) throw AiReviewError("Ключ отклонён")
        }, { checking, _ -> progress.add(checking) })
        val local = ListNetwork(InetAddress.getByName("127.0.0.1") as Inet4Address, 8)
        KeyHttpServer(local, { error("Unused") }, session::submit).use { server ->
            val job = launch(Dispatchers.IO) { server.serve() }
            try {
                val script = File("../tools/key-setup/smoke.mjs").canonicalPath
                val process = ProcessBuilder("node", script, server.url, session.code, session.secret, mode)
                    .redirectErrorStream(true).start()
                try {
                    assertTrue(process.waitFor(15, TimeUnit.SECONDS))
                    assertEquals(process.inputStream.bufferedReader().readText(), 0, process.exitValue())
                } finally { process.destroyForcibly() }
                withTimeout(3_000) { job.join() }
                assertEquals(mode != "blocked", session.saved)
                if (session.saved) {
                    assertEquals(listOf("bad-example-key", "correct-example-key"), keys)
                    assertEquals(listOf(CONNECTED, CONNECTED, DISCONNECTED, CONNECTED, CHECKING, CONNECTED, CHECKING), progress)
                } else assertTrue(keys.isEmpty() && progress.isEmpty())
            } finally { job.cancelAndJoin() }
        }
    }
}
