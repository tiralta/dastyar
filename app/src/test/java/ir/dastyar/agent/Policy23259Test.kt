package ir.dastyar.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.32.60 §158: before the echo delay is locked the energy threshold uses a conservative own-echo ceiling (gate 52964510401 API34 §91: echo raw/ref 0.066, ERLE 0, learned coupling 0.01). */
class Policy23259Test {
    private val root = listOf(java.io.File("src/main/java/ir/dastyar/agent"), java.io.File("app/src/main/java/ir/dastyar/agent")).first { it.isDirectory }

    /** the real log: calibration + learning frames before the echo arrived (residual tiny vs ref), then echo with ERLE 0 and residual≈raw */
    private fun confirms(aligned: Boolean, echoRaw: Double, ref: Double, nearEnd: Boolean?): Boolean {
        val vad = BargeVad(minAbs = 350.0)
        repeat(40) { vad.feed(BargeVad.Frame(100.0, 100.0, 10000.0, 0.1, true, 0.0, false, aligned)) }
        for (k in 0 until 60) {
            val j = 1.0 + (k % 5) * 0.01
            if (vad.feed(BargeVad.Frame(echoRaw * j, echoRaw * j + 4, ref, 0.11, true, 0.0, nearEnd, aligned)) == BargeVad.Event.CONFIRMED) return true
        }
        return false
    }

    @Test fun real_log_echo_never_confirms_before_lock() {
        assertFalse(confirms(false, 665.0, 10145.0, true))
        assertFalse(confirms(false, 641.0, 4819.0, true))
    }

    @Test fun echo_table_before_lock_over_levels_and_verdicts() {
        var rows = 0
        for (ref in listOf(3000.0, 4819.0, 6000.0, 9793.0, 10145.0, 12000.0))
            for (cpl in listOf(0.03, 0.043, 0.066, 0.1, 0.13))
                for (near in listOf<Boolean?>(true, false, null)) {
                    val raw = ref * cpl
                    if (raw < 360.0) continue
                    assertFalse("ref=$ref cpl=$cpl near=$near", confirms(false, raw, ref, near))
                    rows++
                }
        assertTrue("rows=$rows", rows >= 20)
    }

    @Test fun clearly_louder_user_passes_before_lock() {
        assertTrue(confirms(false, 5200.0, 9000.0, true))
        assertTrue(confirms(false, 3600.0, 6000.0, true))
    }

    @Test fun threshold_has_ceiling_only_when_unlocked_and_playing() {
        val vad = BargeVad(minAbs = 350.0)
        repeat(40) { vad.feed(BargeVad.Frame(100.0, 100.0, 10000.0, 0.1, true, 0.0, false, true)) }
        val locked = vad.threshold(10000.0, true)
        val unlocked = vad.threshold(10000.0, false)
        assertTrue(unlocked >= 1.6 * BargeVad.UNLOCKED_COUPLING * 10000.0 - 1e-6)
        assertTrue(unlocked > locked)
        assertEquals(vad.threshold(10000.0), locked, 1e-9)
        assertEquals(vad.threshold(100.0, true), vad.threshold(100.0, false), 1e-9)
        assertEquals(vad.threshold(-1.0, true), vad.threshold(-1.0, false), 1e-9)
    }

    @Test fun wiring_frame_gets_aligned_into_the_threshold() {
        val s = java.io.File(root, "BargeVad.kt").readText()
        assertTrue(s.contains("threshold(f.ref, f.aligned)"))
    }
}
