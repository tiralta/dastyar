package ir.dastyar.agent

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.32.62 §160 (TS-20261230-01, D-008 option 2): a §109 cut capture goes to ONE model call as owner span + separator + whole capture. */
class Policy23260Test {
    private val root = listOf(java.io.File("src/main/java/ir/dastyar/agent"), java.io.File("app/src/main/java/ir/dastyar/agent")).first { it.isDirectory }
    private fun pcm(ms: Int, v: Int = 1000): ByteArray { val b = ByteArray(ms * 32); for (i in 0 until ms * 16) { val x = if (i % 2 == 0) v else -v; b[2 * i] = (x and 0xff).toByte(); b[2 * i + 1] = ((x shr 8) and 0xff).toByte() }; return b }

    /** varied Persian commands: the rule must depend on the audio spans only, never on what was said */
    private val sentences = listOf(
        "به علی بگو دیر می‌رسم", "یه آهنگ آرام بذار", "اینستاگرام رو باز کن", "برای مامان پیام بفرست که شام نمیام",
        "ساعت شش صبح بیدارم کن", "چراغ قوه رو روشن کن", "به سارا زنگ بزن", "میشه صدا رو کم کنی؟",
        "واتساپ رو بالا بیار", "یه یادآوری برای فردا بذار", "هوای فردا چطوره", "عکس آخر رو برای رضا بفرست",
        "وای‌فای رو خاموش کن", "تو تلگرام به مریم بگو فردا میام", "آهنگ بعدی", "میخوام به بابا پیام بدم",
        "اون برنامه رو ببند", "برو به صفحه اصلی", "روشنایی رو زیاد کن", "یه زنگ هشدار برای ده شب بذار",
        "رو به هم بگو", "بلوتوث رو وصل کن")

    @Test fun two_part_is_owner_plus_separator_plus_whole() {
        val owner = pcm(3800); val whole = pcm(5500, 700)
        val out = Policy23260.twoPart(whole, owner, true)!!
        assertEquals(owner.size + Policy23260.GAP_MS * 32 + whole.size, out.size)
        assertArrayEquals(owner, out.copyOfRange(0, owner.size))
        assertArrayEquals(whole, out.copyOfRange(out.size - whole.size, out.size))
    }

    @Test fun separator_is_never_exact_zero_so_transport_gap_removal_keeps_it() {
        val s = Policy23260.separator()
        assertEquals(Policy23260.GAP_MS * 32, s.size)
        var zeroRun = 0; var maxRun = 0
        for (i in 0 until s.size / 2) { val v = (s[2 * i].toInt() and 0xff) or (s[2 * i + 1].toInt() shl 8); if (v == 0) zeroRun++ else zeroRun = 0; maxRun = maxOf(maxRun, zeroRun) }
        assertEquals(0, maxRun)
    }

    @Test fun plain_input_when_nothing_was_cut() {
        val whole = pcm(4000)
        assertNull(Policy23260.twoPart(whole, null, true))            // no narrower span
        assertNull(Policy23260.twoPart(whole, whole, true))           // same size
        assertNull(Policy23260.twoPart(whole, pcm(5000), true))       // never longer
        assertNull(Policy23260.twoPart(whole, ByteArray(0), true))
        assertNull(Policy23260.twoPart(whole, pcm(2000), false))      // no other voices ⇒ unchanged path
    }

    @Test fun too_long_falls_back_to_owner_span() {
        assertNull(Policy23260.twoPart(pcm(23_000), pcm(4000), true))
        assertNotNull(Policy23260.twoPart(pcm(12_000), pcm(4000), true))
    }

    @Test fun persian_table_is_independent_of_the_words_spoken() {
        var rows = 0
        for ((i, s) in sentences.withIndex()) {
            val ownerMs = 1500 + (s.length * 90) % 3500
            val wholeMs = ownerMs + 400 + (i * 137) % 2500
            val out = Policy23260.twoPart(pcm(wholeMs), pcm(ownerMs), true)
            assertNotNull(s, out)
            assertEquals(s, ownerMs + Policy23260.GAP_MS + wholeMs, out!!.size / 32)
            assertNull(s, Policy23260.twoPart(pcm(wholeMs), pcm(ownerMs), false))
            rows++
        }
        assertTrue(rows >= 20)
    }

    @Test fun rule_is_only_added_for_two_part_input() {
        assertEquals("", Policy23260.rule(false))
        assertTrue(Policy23260.rule(true).contains("TWO parts"))
        assertTrue(Policy23260.rule(true).contains("never write the background voices"))
        val base = SttContext.Request(emptyList(), null, emptyList(), null, otherVoices = true)
        val p1 = SttContext.buildPrompt(base, "")
        val p2 = SttContext.buildPrompt(base.copy(twoPart = true), "")
        assertFalse(p1.contains("TWO parts")); assertTrue(p2.contains("TWO parts")); assertTrue(p2.contains(MainSpeaker.RULE))
    }

    @Test fun wiring_cloud_stt_gets_the_two_part_audio_in_one_call() {
        val svc = java.io.File(root, "AgentService.kt").readText()
        assertTrue(svc.contains("Policy23260.twoPart(heard.pcm, heard.sttPcm, heard.otherVoices)"))
        assertTrue(svc.contains("sttInContext(twoPartPcm ?: heard.forStt"))
        assertTrue(svc.contains("twoPart = twoPartPcm != null"))
        assertTrue(java.io.File(root, "SttContext.kt").readText().contains("Policy23260.rule(req.twoPart)"))
    }
}
