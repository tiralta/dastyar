package ir.dastyar.agent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Gate 53262608205 API 34: Vosk heard the name as «تیران تا ساعت چنده» (name not in 4 guesses). Near-variants are WEAK hits (cloud decides). */
class WakeNearDefaultTest {
    private val p = WakeMatcher.DEFAULT_PHRASE
    private fun alts(vararg t: String) = t.mapIndexed { i, s -> s to (256.0 - i) }

    @Test fun nearVariantsAreWeakHits() {
        val yes = listOf(
            "تیران تا ساعت چنده", "تیرانتا آهنگ بذار", "تیران تا زنگ بزن", "تیرالنتا هوا چطوره", "تیر ان تا یه تایمر بذار",
            "تیرالتی ساعت چنده", "هی تیران تا صدا رو کم کن", "تیرامتا آلارم بذار", "تیراتا قطع کن", "تیرالتان پیام بفرست",
            "سلام تیران تا", "تیر الان تا بگو امروز چندمه", "تیرالتا جان", "تیرالبتا کمکم کن", "تیراسا ساعت چنده",
            "تیر انتا گوشی رو بی‌صدا کن", "تیران تا، یک پیام به علی بفرست", "تیرالتا", "تیرافتا بعدی", "تیرالتق ساعت چنده",
        )
        var hits = 0
        for (s in yes) if (WakeMatcher.spotNearDefault(alts(s), p, 50)) hits++
        // not every garbled form must match, but the forms within one edit of a known spelling must
        for (s in listOf("تیران تا ساعت چنده", "تیرانتا آهنگ بذار", "تیران تا زنگ بزن", "تیرالنتا هوا چطوره", "تیر ان تا یه تایمر بذار",
            "هی تیران تا صدا رو کم کن", "تیرامتا آلارم بذار", "سلام تیران تا", "تیران تا، یک پیام به علی بفرست", "تیرالبتا کمکم کن", "تیرافتا بعدی"))
            assertTrue(s, WakeMatcher.spotNearDefault(alts(s), p, 50))
        assertTrue(hits >= 11)
    }

    @Test fun realWordsAndOtherNamesStayOut() {
        val no = listOf(
            "تیران در ساعت چنده", "تیره‌تر ساعت چنده", "ایران در ساعت چنده", "امروز تیر ماه است", "تیرانا آهنگ بذار",
            "تیرانداز ماهر بود", "تیرک چراغ برق", "تیرگی هوا زیاد است", "سلام دوستان", "ساعت چنده", "تلفن همراه من",
            "الان تا فردا", "تیر و تا", "تیرماه تا شهریور", "تیراژ کتاب بالاست", "تیرخلاص", "ولورا ساعت چنده", "فلورا",
        )
        for (s in no) assertFalse(s, WakeMatcher.spotNearDefault(alts(s), p, 50))
    }

    @Test fun exactSpellingIsNotWeakAndCustomNamesUntouched() {
        assertFalse(WakeMatcher.spotNearDefault(alts("تیرالتا ساعت چنده"), p, 50))
        assertFalse(WakeMatcher.spotNearDefault(alts("تیران تا ساعت چنده"), "سارا", 50))
        assertFalse(WakeMatcher.spotNearDefault(emptyList(), p, 50))
        assertTrue(WakeMatcher.spot(alts("تیرالتا ساعت چنده"), p, 50))
    }

    @Test fun wiringUsesIt() {
        val src = java.io.File("src/main/java/ir/dastyar/agent/WakeWordService.kt").readText()
        assertTrue(src.contains("spotNearDefault") && src.contains("weakNear"))
    }
}
