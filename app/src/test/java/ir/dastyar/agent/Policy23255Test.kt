package ir.dastyar.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.32.56 §154: the STT end is never earlier than keptTo − 1000 ms when the windows carry levels (gate 52832762723 API 30 owner_bg_lock1:
 * the other voice overlapped the owner from t=0, CAM++ scored the later windows «absent», the §143 cut at last OWNER window + 300 removed
 * the owner's «ساعت…»). Marks without levels keep the §143 rule.
 */
class Policy23255Test {
    private fun marks(s: String): List<OwnerTrack.Mark> = s.trim().split(Regex("\\s+")).map { t ->
        val (e, rl) = t.split(':')
        val r = rl.substringBefore('/')
        val lvl = if ('/' in rl) rl.substringAfter('/').toDouble() else Double.NaN
        val seg = when (r.last()) { 'O' -> OwnerTrack.Seg.OWNER; 'A' -> OwnerTrack.Seg.ABSENT; else -> OwnerTrack.Seg.UNSURE }
        OwnerTrack.Mark(e.toLong(), r.dropLast(1).toDouble(), seg, lvl)
    }

    private fun pcm(vararg parts: Pair<Long, Int>): ShortArray {
        val out = ArrayList<Short>(); var t = 0L
        for ((until, a) in parts) { while (t < until) { repeat(16) { out.add(a.toShort()) }; t++ } }
        return out.toShortArray()
    }

    /** owner overlapped from t=0: O windows to 2000 only, then absent/unsure scores although the owner still speaks (the API 30 failure) */
    private fun overlap(endTo: Long): String {
        val sb = StringBuilder("1500:0.53O/3000 2000:0.50O/3000")
        var t = 2500L; var i = 0
        while (t <= endTo) { sb.append(" $t:0.${15 + (i % 3) * 5}${if (i % 2 == 0) 'A' else 'U'}/2800"); t += 500; i++ }
        return sb.toString()
    }

    @Test fun overlap_keeps_the_tail_instead_of_cutting_at_2300() {
        for ((to, want) in listOf(3500L to 2500L, 4000L to 3000L, 4500L to 3500L, 5000L to 4000L, 5500L to 4500L, 6000L to 5000L, 6500L to 5500L)) {
            val m = marks(overlap(to))
            val s = OwnerTrack.sttSpan(m, 0L to to)
            assertEquals("keep 0–$to", 0L to want, s)
            assertTrue("the owner's words at 2.0–2.5 s (×1.39 stretch) stay inside", s.second >= 2500)
        }
        // the exact windows of the failing run: keep 0–4500
        assertEquals(0L to 3500L, OwnerTrack.sttSpan(marks("1500:0.53O/3000 2000:0.50O/3000 2500:0.17A/2800 3000:0.20A/2800 3500:0.22U/2800 4000:0.25A/2800 4500:0.20A/2800"), 0L to 4500L))
    }

    @Test fun table() {
        data class Row(val name: String, val marks: String, val keep: Pair<Long, Long>, val want: Pair<Long, Long>, val owner: Long = -1L)
        val ov = "1500:0.53O/3000 2000:0.50O/3000 2500:0.17A/2800 3000:0.20A/2800 3500:0.22U/2800 4000:0.25A/2800"
        val rows = listOf(
            Row("window end later than the floor stays", "1500:0.60O/3000 2000:0.62O/3000 2500:0.60O/3000 3000:0.58O/3000 3500:0.30A/2800 4000:0.30A/2800", 0L to 4000L, 0L to 3300L),
            Row("no levels: §143 rule unchanged", "1500:0.53O 2000:0.50O 2500:0.17A 3000:0.20A 3500:0.22U 4000:0.25A", 0L to 4000L, 0L to 2300L),
            Row("levels only on some windows still count", "1500:0.53O 2000:0.50O 2500:0.17A 3000:0.20A 3500:0.22U 4000:0.25A/2800", 0L to 4000L, 0L to 3000L),
            Row("ends on an owner window: whole keep", "1500:0.60O/3000 2000:0.30A/2800 2500:0.55O/3000", 0L to 2500L, 0L to 2500L),
            Row("no owner window: whole keep", "1500:0.30A/2800 2000:0.40U/2800 2500:0.36U/2800", 0L to 2500L, 0L to 2500L),
            Row("kept start later keeps the start", ov, 1000L to 4000L, 1000L to 3000L),
            Row("floor result shorter than 1 s: whole keep", "1500:0.60O/3000 2000:0.40U/2800 2500:0.38U/2800", 1000L to 2500L, 1000L to 2500L),
            Row("known owner end later than the floor", ov, 0L to 4000L, 0L to 3400L, owner = 3100L),
            Row("known owner end before the floor", ov, 0L to 4000L, 0L to 3000L, owner = 2100L),
            Row("owner end reaching the kept end: whole keep", ov, 0L to 4000L, 0L to 4000L, owner = 3900L),
            Row("bad keep as given", ov, 0L to -1L, 0L to -1L),
            Row("keep start negative as given", ov, -5L to 4000L, -5L to 4000L),
            Row("short kept range 0–2500: floor 1500 < window end 2300", "1500:0.53O/3000 2000:0.50O/3000 2500:0.20A/2800", 0L to 2500L, 0L to 2300L),
            Row("very long capture 0–9000", overlap(9000L), 0L to 9000L, 0L to 8000L),
            Row("owner windows to 3500 (a passing run): cut 3800 stays", "1500:0.53O/3000 2000:0.50O/3000 2500:0.52O/3000 3000:0.55O/3000 3500:0.50O/3000 4000:0.2A/2800 4500:0.2A/2800 5000:0.2A/2800", 0L to 5000L, 0L to 4000L),
            Row("level NaN on every window = unknown", "1500:0.53O 2000:0.50O 2500:0.17A 3000:0.20A", 0L to 3000L, 0L to 2300L),
        )
        for (r in rows) assertEquals(r.name, r.want, OwnerTrack.sttSpan(marks(r.marks), r.keep, ownerEndMs = r.owner))
        assertTrue(rows.size >= 15)
    }

    @Test fun with_energy_rule_the_floor_still_applies() {
        val m = marks("1500:0.53O/3000 2000:0.50O/3000 2500:0.17A/2800 3000:0.20A/2800 3500:0.22U/2800 4000:0.25A/2800 4500:0.20A/2800")
        val keep = 0L to 4500L
        // owner loud to 2400 only, then quiet: the energy end 2400 + 300 = 2700 would cut; the floor holds 3500
        assertEquals(0L to 3500L, OwnerTrack.sttSpan(m, keep, pcm = pcm(2400L to 3000, 5000L to 300)))
        // owner loud to 4300 (the real owner end ≈ 4.4 s): max(lastO − 1000, 4300 + 300) = 4600 ⇒ the window rule end, floored ⇒ 3500
        assertEquals(0L to 3500L, OwnerTrack.sttSpan(m, keep, pcm = pcm(4300L to 3000, 5000L to 300)))
        // no frame loud enough: window rule + floor
        assertEquals(0L to 3500L, OwnerTrack.sttSpan(m, keep, pcm = pcm(5000L to 100)))
        // never beyond the kept end
        assertTrue(OwnerTrack.sttSpan(m, keep, pcm = pcm(5000L to 3000)).second <= 4500)
    }

    @Test fun floor_is_documented_and_wired() {
        val root = listOf(java.io.File("src/main/java/ir/dastyar/agent"), java.io.File("app/src/main/java/ir/dastyar/agent")).first { it.isDirectory }
        val s = java.io.File(root, "Policy23223.kt").readText()
        assertTrue(s.contains("STT_TAIL_FLOOR_MS = 1000L") && s.contains("sttSpanRaw("))
    }
}
