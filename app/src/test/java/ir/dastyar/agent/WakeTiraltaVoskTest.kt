package ir.dastyar.agent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Gate 53244570601 API 30/34: Vosk wrote the name as «تیر آلترا» for a synthetic voice (name not in 7 guesses). */
class WakeTiraltaVoskTest {
    private val p = WakeMatcher.DEFAULT_PHRASE
    private val t = WakeMatcher.spotTargets(p)

    @Test fun voskMisspellingsOfTheNameAreSpotted() {
        val yes = listOf(
            "تیر آلترا ساعت چنده", "تیرالترا آهنگ بذار", "تیر ال ترا زنگ بزن", "تیرلترا هوا چطوره", "تیر لترا یه تایمر بذار",
            "تیرالتره ساعت چنده", "هی تیر آلترا صدا رو کم کن", "تیر آل تا ساعت چنده", "تیرا لتا قطع کن", "تیر آلتا آلارم بذار",
            "تیرالتا واتساپ رو باز کن", "تیر ال تا پیام بفرست", "سلام تیرالترا", "تیر الترا بگو امروز چندمه", "تیرالترا جان کمکم کن",
            "تیرلترا! گوشی رو بی‌صدا کن", "تیر آلترا، یک پیام به علی بفرست", "ولو را ساعت چنده", "تیرا لترا بعدی", "تیر آلترا",
        )
        for (s in yes) assertTrue(s, WakeMatcher.containsJoined(s, t))
    }

    @Test fun realWordsStillRejected() {
        val no = listOf(
            "تیران در ساعت چنده", "تیره‌تر ساعت چنده", "ایران در ساعت چنده", "تیران ساعت چنده", "امروز تیر ماه است", "تیر و تا",
            "آلترا ساعت چنده", "لترا بیا", "فلورا", "لورا بیا", "تیرانا آهنگ بذار", "سلام دوستان",
        )
        for (s in no) assertFalse(s, WakeMatcher.containsJoined(s, t))
    }
}
