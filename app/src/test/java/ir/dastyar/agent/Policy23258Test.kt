package ir.dastyar.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.32.59 §157: BargeVad FEATURE mode needs a locked echo delay; before the lock the verdict is not trusted and the energy/echo-ratio path decides. */
class Policy23258Test {
    private val root = listOf(java.io.File("src/main/java/ir/dastyar/agent"), java.io.File("app/src/main/java/ir/dastyar/agent")).first { it.isDirectory }

    private fun base(aligned: Boolean) = BargeVad.Frame(347.0, 390.0, 9793.0, 0.11, true, 0.0, true, aligned)

    @Test fun mode_table_over_erle_ref_alignment_and_verdict() {
        val vad = BargeVad(minAbs = 250.0)
        var rows = 0
        for (aligned in listOf(true, false)) for (erle in listOf(Double.NaN, -5.0, 0.0, 1.0, 2.9, 3.0, 6.0, 12.0))
            for (near in listOf<Boolean?>(true, false, null)) for (ref in listOf(-1.0, 100.0, 150.0, 2000.0, 9793.0)) {
                val f = BargeVad.Frame(300.0, 400.0, ref, 0.1, true, erle, near, aligned)
                val want = ref > BargeVad.REF_ACTIVE && near != null && aligned && !(erle >= BargeVad.ERLE_OK)
                assertEquals("aligned=$aligned erle=$erle near=$near ref=$ref", if (want) BargeVad.Mode.FEATURE else BargeVad.Mode.ENERGY, vad.modeFor(f))
                rows++
            }
        assertTrue(rows >= 20)
    }

    @Test fun default_frame_is_aligned_so_older_callers_keep_feature_mode() {
        assertTrue(BargeVad.Frame(1.0, 1.0, 1.0, 0.1, true).aligned)
        assertEquals(BargeVad.Mode.FEATURE, BargeVad().modeFor(BargeVad.Frame(300.0, 400.0, 5000.0, 0.1, true, 0.0, true)))
    }

    /** gate 52943214582 API 30 / 52902208518 API 34: own TTS echo (raw/ref≈0.04, ERLE 0, delay not locked yet) must not stop the voice. */
    @Test fun own_echo_before_delay_lock_never_confirms() {
        val vad = BargeVad(minAbs = 250.0)
        repeat(12) { vad.feed(BargeVad.Frame(40.0, 40.0, 11000.0, 0.1, true, 0.0, false, false)) }
        var confirmed = false
        for (k in 0 until 80) {
            val ev = vad.feed(BargeVad.Frame(347.0 + (k % 5), 390.0 + (k % 7), 9793.0 + k, 0.11, true, 0.0, true, false))
            if (ev == BargeVad.Event.CONFIRMED) confirmed = true
        }
        assertFalse("echo confirmed as user speech before the delay lock", confirmed)
        assertEquals(BargeVad.Mode.ENERGY, vad.lastMode)
    }

    @Test fun same_frames_after_delay_lock_use_the_feature_verdict() {
        val vad = BargeVad(minAbs = 250.0)
        repeat(12) { vad.feed(BargeVad.Frame(40.0, 40.0, 11000.0, 0.1, true, 0.0, false, true)) }
        var confirmed = false
        for (k in 0 until 20) if (vad.feed(BargeVad.Frame(347.0, 390.0, 9793.0, 0.11, true, 0.0, true, true)) == BargeVad.Event.CONFIRMED) confirmed = true
        assertTrue(confirmed)
        assertEquals(BargeVad.Mode.FEATURE, vad.lastMode)
    }

    @Test fun loud_user_over_echo_is_still_heard_without_lock() {
        val vad = BargeVad(minAbs = 250.0)
        repeat(30) { vad.feed(BargeVad.Frame(300.0, 450.0, 9000.0, 0.1, true, 0.0, false, false)) }
        var confirmed = false
        for (k in 0 until 30) if (vad.feed(BargeVad.Frame(4800.0, 5000.0, 9000.0, 0.12, true, 0.0, true, false)) == BargeVad.Event.CONFIRMED) confirmed = true
        assertTrue("a clearly louder user must still barge in before the lock", confirmed)
    }

    @Test fun wiring_passes_delay_known_to_the_frame() {
        val s = java.io.File(root, "AudioCapture.kt").readText()
        assertTrue(s.contains("aligned = if (ttsAec.used) ttsAec.delayKnown else if (ownAec.used) ownAec.delayKnown else true"))
        assertTrue(java.io.File(root, "BargeVad.kt").readText().contains("f.nearEnd != null && f.aligned"))
    }
}
