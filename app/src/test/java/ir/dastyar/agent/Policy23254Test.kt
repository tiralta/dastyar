package ir.dastyar.agent

import java.io.File
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.32.55 §153: the voice check hears the same owner-only part as the STT. */
class Policy23254Test {
    private val whole = ByteArray(5500 * 32)
    private val owner = ByteArray(3800 * 32)

    @Test fun ownerOnlyPartWhenOtherVoicesWereCut() { assertSame(owner, Policy23254.voiceInput(whole, owner, true)) }
    @Test fun wholeWhenNoOtherVoices() { assertSame(whole, Policy23254.voiceInput(whole, owner, false)) }
    @Test fun wholeWhenNoNarrowerSpan() {
        assertSame(whole, Policy23254.voiceInput(whole, null, true))
        assertSame(whole, Policy23254.voiceInput(whole, ByteArray(0), true))
        assertSame(whole, Policy23254.voiceInput(whole, ByteArray(whole.size), true))
        assertSame(whole, Policy23254.voiceInput(whole, ByteArray(whole.size + 2), true))
    }
    @Test fun wiring() {
        val root = listOf(File("src/main/java/ir/dastyar/agent"), File("app/src/main/java/ir/dastyar/agent")).first { it.isDirectory }
        val svc = File(root, "AgentService.kt").readText()
        assertTrue("gate audio must be forVoice", svc.contains("} ?: heard.forVoice") && svc.contains("gatePcm !== heard.forVoice"))
        assertTrue(File(root, "AudioCapture.kt").readText().contains("Policy23254.voiceInput(pcm, sttPcm, otherVoices)"))
    }
}
