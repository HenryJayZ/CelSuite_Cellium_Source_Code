package HenryJayZ.CelSuite.Cellium.net

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * End-to-end send path over a free keyless OpenAI-compatible endpoint.
 * Runs under Robolectric so the real org.json + OkHttp stack is live.
 * Proves the exact code Henny's "hii" travels: payload -> SSE -> onDone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SendPathTest {

    @Test
    fun send_reachesADoneCallback() {
        val done = CountDownLatch(1)
        val full = AtomicReference("")
        val err = AtomicReference("")
        ChatClient.complete(
            provider = "Custom (OpenAI)",
            model = "openai",
            baseUrl = "https://text.pollinations.ai/openai",
            apiKey = "nokey",
            messages = listOf(ChatClient.ChatMsg("user", "Say OK")),
            system = "",
            listener = object : ChatClient.Listener {
                val acc = StringBuilder()
                override fun onStatus(s: String) {}
                override fun onDelta(t: String) { acc.append(t) }
                override fun onDone(f: String) {
                    full.set(f.ifBlank { acc.toString() })
                    done.countDown()
                }
                override fun onError(msg: String) {
                    err.set(msg)
                    done.countDown()
                }
            },
        )
        assertTrue("timed out", done.await(90, TimeUnit.SECONDS))
        assertTrue("send failed: ${err.get()}", full.get().isNotBlank())
    }
}
