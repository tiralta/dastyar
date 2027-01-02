package ir.dastyar.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** REBRAND stage 1b: wake word «تیرالتا» is the default; the old «ولورا» is still accepted for one release. */
class WakeTiraltaTest {
    private val p = WakeMatcher.DEFAULT_PHRASE

    @Test fun defaultsAreTiralta() {
        assertEquals("تیرالتا", WakeMatcher.DEFAULT_PHRASE)
        assertEquals("tiralta", WakeMatcher.DEFAULT_LATIN)
        assertEquals("ولورا", WakeMatcher.LEGACY_PHRASE)
        assertEquals("تیرالتا", Identity.assistantName(" "))
    }

    @Test fun newNameAcceptedInVariedSentences() {
        val yes = listOf(
            "تیرالتا ساعت چنده", "تیرالتا، آهنگ بذار", "هی تیرالتا زنگ بزن به مامان", "تیرالتا", "Tiralta, play music",
            "tiralta what time is it", "تیرالتا جان هوا چطوره", "تیرالتای عزیز یه تایمر بذار", "تیرالطا صدا رو کم کن",
            "تیرلتا آلارم بذار", "تیرالتا  لطفا واتساپ رو باز کن",
            "تیرالتا جون بگو امروز چندمه", "سلام تیرالتا", "تیـرالتا قطع کن", "تیرالتا گوشی رو بی‌صدا کن",
            "تیرالتا یک پیام به علی بفرست", "تیرالتا! کمکم کن", "تیرالتاجان برام آهنگ پخش کن",
        )
        for (s in yes) assertTrue(s, WakeMatcher.verifyTranscript(s, p))
    }

    @Test fun oldNameStillAcceptedAsFallback() {
        val old = listOf("ولورا ساعت چنده", "Velora, play music", "ولورا، آهنگ بذار", "هی ولورا زنگ بزن", "ولوراجان هوا چطوره")
        for (s in old) assertTrue(s, WakeMatcher.verifyTranscript(s, p))
        for (s in old) assertTrue(s, WakeMatcher.verifyTranscript(s, WakeMatcher.LEGACY_PHRASE))
        assertTrue(WakeMatcher.aliases(p).containsAll(listOf("تیرالتا", "Tiralta", "ولورا", "Velora")))
        assertTrue(WakeMatcher.isDefaultPhrase("ولورا"))
        assertTrue(WakeMatcher.isDefaultPhrase("Tiralta"))
    }

    @Test fun lookalikeWordsRejected() {
        val no = listOf("امروز هوا سرده", "تیر و تا", "سلام دوستان", "لتا", "آلتا ساعت چنده", "تیرانا آهنگ بذار", "", "فلورا", "لورا بیا")
        for (s in no) assertFalse(s, WakeMatcher.verifyTranscript(s, p))
    }

    @Test fun stripWakeRemovesEitherName() {
        assertEquals("آهنگ بذار", VoiceText.stripWake("تیرالتا آهنگ بذار", p))
        assertEquals("آهنگ بذار", VoiceText.stripWake("تیرالتا، آهنگ بذار", p))
        assertEquals("play music", VoiceText.stripWake("Tiralta, play music", p))
        assertEquals("آهنگ بذار", VoiceText.stripWake("ولورا آهنگ بذار", p))
        assertEquals("", VoiceText.stripWake("تیرالتا", p))
    }

    @Test fun spotFindsNewNameSplitByVosk() {
        assertTrue(WakeMatcher.containsJoined("تیر ال تا ساعت چنده", WakeMatcher.spotTargets(p)))
        assertTrue(WakeMatcher.containsJoined("تیرا لتا بعدی", WakeMatcher.spotTargets(p)))
        assertTrue(WakeMatcher.containsJoined("ولو را ساعت چنده", WakeMatcher.spotTargets(p)))
        assertFalse(WakeMatcher.containsJoined("امروز تیر ماه است", WakeMatcher.spotTargets(p)))
    }
}
