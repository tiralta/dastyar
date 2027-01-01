package ir.dastyar.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.32.61 §159: the background-audio level rule uses frame RMS without transport dropouts (table tests, synthetic chant). */
class Policy23261Test {
    private val root = listOf(java.io.File("src/main/java/ir/dastyar/agent"), java.io.File("app/src/main/java/ir/dastyar/agent")).first { it.isDirectory }
    private fun src(name: String) = java.io.File(root, name).readText()

    /** a continuous chant: 16 kHz sine, amplitude swings 2000…3200 slowly, never exact zero */
    private fun chant(n: Int): ShortArray = ShortArray(n) {
        val amp = 2600 + 600 * Math.sin(it / 16000.0 * 2 * Math.PI * 0.7)
        val v = (Math.sin(it * 0.09) * amp).toInt(); (if (v == 0) 1 else v).toShort()
    }
    /** API 30 transport: a [gap]-sample run of zeros every [period] samples */
    private fun gapped(p: ShortArray, gap: Int, period: Int, phase: Int = 0): ShortArray {
        val o = p.copyOf(); var s = phase
        while (s < o.size) { for (k in s until minOf(s + gap, o.size)) o[k] = 0; s += period }
        return o
    }
    private fun frames(p: ShortArray, active: Boolean): DoubleArray = DoubleArray(p.size / 320) { f ->
        val b = p.copyOfRange(f * 320, f * 320 + 320)
        if (active) DigitalGap.activeRms(b, 320) else Math.sqrt(b.sumOf { it.toDouble() * it } / 320)
    }
    private fun passes(r: DoubleArray, noise: Double = 13.0): Int {
        val bg = BackgroundAudio(); var hits = 0
        for (x in r) if (bg.feed(x, noise)) hits++
        return hits
    }

    @Test fun cleanMicUnchanged() {
        val p = chant(32000)
        val a = frames(p, false); val b = frames(p, true)
        for (i in a.indices) assertEquals("frame $i", a[i], b[i], 1e-9)
    }

    @Test fun gapOnlyFrameIsZero() {
        assertEquals(0.0, DigitalGap.activeRms(ShortArray(320), 320), 0.0)
        assertEquals(0.0, DigitalGap.activeRms(ShortArray(320) { 0 }, 100), 0.0)
    }

    @Test fun mutedSourceStaysZero() {
        for (n in listOf(20, 100, 320)) assertEquals("n=$n", 0.0, DigitalGap.activeRms(ShortArray(320), n), 0.0)
    }

    @Test fun gapDoesNotChangeFrameLevel() {
        val p = chant(320)
        val clean = DigitalGap.activeRms(p, 320)
        // gaps of 3..14 ms inside a frame (48..224 samples), at several positions
        val rows = listOf(48 to 0, 100 to 10, 160 to 60, 224 to 0, 224 to 50, 230 to 90, 120 to 150, 200 to 100, 64 to 250)
        for ((gap, at) in rows) {
            val g = p.copyOf(); for (k in at until minOf(at + gap, 320)) g[k] = 0
            val act = DigitalGap.activeRms(g, 320)
            val keep = 320 - minOf(gap, 320 - at)
            if (keep >= MIN_ACTIVE) assertEquals("gap=$gap at=$at", clean, act, clean * 0.15)
        }
    }

    @Test fun shortZeroRunsAreKept() {
        val p = chant(320); p[10] = 0; p[11] = 0; p[12] = 0
        val q = p.copyOf(); for (k in 100 until 147) q[k] = 0 // 47 samples = 2.9 ms: not a transport gap
        assertEquals(Math.sqrt(q.sumOf { it.toDouble() * it } / 320), DigitalGap.activeRms(q, 320), 1e-9)
    }

    @Test fun apiThirtyChantIsBackgroundLevel() {
        // the API 30 emulator: ≈ 14 ms of zeros every ≈ 53–61 ms; one table row per period/gap/phase
        val rows = listOf(Triple(224, 853, 0), Triple(224, 853, 300), Triple(220, 972, 100), Triple(232, 900, 500), Triple(240, 976, 40),
            Triple(224, 700, 0), Triple(224, 1000, 777), Triple(236, 860, 123))
        for ((gap, period, phase) in rows) {
            val p = gapped(chant(16000 * 9), gap, period, phase)
            val active = passes(frames(p, true))
            assertTrue("gap=$gap period=$period phase=$phase: active-level hits $active", active > 200)
            // the clean chant is background level; the gapped one must be too (the old raw level is allowed to fail — that was the bug)
            assertTrue(passes(frames(chant(16000 * 9), false)) > 200)
        }
    }

    @Test fun rawLevelWithGapsFailedBefore() {
        // regression anchor: a chant with natural swing (level depth ≈ 2.2 clean) crosses 3 on raw RMS once the API 30 dropouts scale frames by 0.55…1
        val p0 = ShortArray(16000 * 9) {
            val amp = 2800 + 1200 * Math.sin(it / 16000.0 * 2 * Math.PI * 1.3)
            val v = (Math.sin(it * 0.09) * amp).toInt(); (if (v == 0) 1 else v).toShort()
        }
        val p = gapped(p0, 224, 853, 0)
        val raw = passes(frames(p, false)); val act = passes(frames(p, true))
        assertTrue("raw $raw active $act", act > 200 && raw < act)
    }

    @Test fun speechWithPausesIsStillNotBackground() {
        // syllable pauses (quiet frames) keep the depth high with or without gaps: speech is never taken for background
        val sp = ShortArray(16000 * 9) { i ->
            val on = (i / 3200) % 2 == 0 // 200 ms on / 200 ms off
            val v = if (on) (Math.sin(i * 0.09) * 3000).toInt() else (Math.sin(i * 0.3) * 8).toInt()
            (if (v == 0) 1 else v).toShort()
        }
        assertEquals(0, passes(frames(sp, true)))
        assertEquals(0, passes(frames(gapped(sp, 224, 853, 0), true)))
    }

    @Test fun silenceIsNotBackground() {
        val q = ShortArray(16000 * 5) { (if (it % 7 == 0) 5 else 3).toShort() }
        assertEquals(0, passes(frames(q, true)))
    }

    @Test fun wiringUsesActiveRmsOnBothFeeds() {
        val s = src("AudioCapture.kt")
        assertEquals(2, Regex("bg\\.feed\\(DigitalGap\\.activeRms\\(buf, n\\), gate\\.noise\\)").findAll(s).count())
        assertFalse(s.contains("bg.feed(rms,"))
    }
}
