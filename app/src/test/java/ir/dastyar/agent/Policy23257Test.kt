package ir.dastyar.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.32.58 §156: a blank STT answer from a non-faithful model on a multi-voice capture is not used while the faithful model may still answer. */
class Policy23257Test {
    private val root = listOf(java.io.File("src/main/java/ir/dastyar/agent"), java.io.File("app/src/main/java/ir/dastyar/agent")).first { it.isDirectory }
    private val f31 = "gemini-3.1-flash-lite"
    private val f35 = "gemini-3.5-flash-lite"

    private fun json(t: String) = "{\"text\":\"$t\",\"confidence\":0.9,\"uncertain\":[]}"

    @Test fun blank_answers_are_recognised() {
        for (r in listOf(null, "", "  ", "\n", json(""), json("   "), "{\"text\": \"\", \"confidence\": 0.2}", "```json\n{\"text\":\"\"}\n```"))
            assertTrue("blank: «$r»", MainSpeakerRoute.blankAnswer(r))
    }

    @Test fun real_answers_are_not_blank() {
        val sentences = listOf(
            "ساعت چنده؟", "ساعت چند است", "پیام بعدی رو بخون", "روزنامه صبا رو باز کن", "هوا فردا چطوره", "یه آهنگ شاد بذار", "به مامان زنگ بزن",
            "آلارم ساعت شش صبح بذار", "باتری چقدر مونده", "واتساپ رو باز کن", "برو صفحه اصلی", "صدا رو کم کن", "چراغ قوه رو روشن کن", "یادآوری بذار برای فردا",
            "تو کی هستی", "یک تایمر ده دقیقه‌ای", "اینترنت وصله؟", "بگو امروز چندمه", "نقشه رو باز کن", "ببخشید، دوباره بگو", "OK Google time", "ساعت")
        assertTrue(sentences.size >= 20)
        for (s in sentences) {
            assertFalse(s, MainSpeakerRoute.blankAnswer(s))
            assertFalse(s, MainSpeakerRoute.blankAnswer(json(s)))
        }
        assertFalse("escaped quote inside text", MainSpeakerRoute.blankAnswer("{\"text\":\"او گفت \\\"سلام\\\"\"}"))
    }

    @Test fun blank_waits_until_the_deadline_non_blank_keeps_the_cap() {
        val limit = 15000L
        assertEquals(MainSpeakerRoute.graceMs(5300, limit), MainSpeakerRoute.graceMs(5300, limit, false))
        assertEquals(limit - 9200 - 1500, MainSpeakerRoute.graceMs(9200, limit, true))
        assertEquals(limit - 2000 - 1500, MainSpeakerRoute.graceMs(2000, limit, true))
        assertEquals(0L, MainSpeakerRoute.graceMs(14000, limit, true))
        assertTrue(MainSpeakerRoute.graceMs(2000, limit, false) <= MainSpeakerRoute.GRACE_MS)
    }

    @Test fun deadline_is_longer_only_for_multi_voice_with_a_faithful_model() {
        val base = 10900L
        assertEquals(base + MainSpeakerRoute.FAITHFUL_EXTRA_MS, MainSpeakerRoute.deadlineMs(base, true, listOf(f31, f35)))
        assertEquals(base, MainSpeakerRoute.deadlineMs(base, false, listOf(f31, f35)))
        assertEquals(base, MainSpeakerRoute.deadlineMs(base, true, listOf(f35)))
        assertEquals(base, MainSpeakerRoute.deadlineMs(base, true, emptyList()))
    }

    @Test fun wiring() {
        val s = java.io.File(root, "GeminiClient.kt").readText()
        if (!s.contains("MainSpeakerRoute.blankAnswer(t)")) throw AssertionError("GeminiClient must classify the answer as blank")
        if (!s.contains("MainSpeakerRoute.deadlineMs(baseLimit, otherVoices, all)")) throw AssertionError("deadline must use the multi-voice extension")
        if (!s.contains("withTimeoutOrNull(limit) { done.await() }")) throw AssertionError("overall wait must use the extended limit")
    }
}
