package ir.dastyar.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 2.32.57 §155: isMusicActive alone, right after our own playback ended, is our own tail (gate 52856691375 API 30 speech_flat_lock1) */
class Policy23256Test {
    private val music = OtherPlayback.Config(OtherPlayback.USAGE_MEDIA, OtherPlayback.CONTENT_MUSIC)
    private val speech = OtherPlayback.Config(OtherPlayback.USAGE_MEDIA, OtherPlayback.CONTENT_SPEECH)

    private fun d(configs: List<OtherPlayback.Config>, ago: Long, own: Boolean = false, speaking: Boolean = false, flag: Boolean = true) =
        OtherPlayback.detect(configs, ownPlayer = own, ownSpeaking = speaking, musicActive = flag, ownEndedAgoMs = ago)

    @Test fun flagAloneAfterOwnSentenceIsOurTail() {
        // (ms since our playback ended, expected «other audible»): the two values seen in the gate log are 1563 and 2282
        val table = listOf(0L to false, 100L to false, 1563L to false, 2282L to false, 4000L to false, 5999L to false,
            6000L to true, 6001L to true, 20_000L to true, 600_000L to true, -1L to true)
        for ((ago, want) in table) assertEquals("ago=$ago", want, d(emptyList(), ago))
    }

    @Test fun realPlaybackIsNeverHiddenByTheTail() {
        for (ago in listOf(-1L, 0L, 1563L, 5999L, 6000L, 30_000L)) {
            assertTrue("music config ago=$ago", d(listOf(music), ago))
            assertTrue("two configs, one ours ago=$ago", d(listOf(music, music), ago, own = true))
            assertTrue("speech + music ago=$ago", d(listOf(music, speech), ago, speaking = true))
        }
    }

    @Test fun otherInvariantsUnchanged() {
        for (ago in listOf(-1L, 1500L, 9000L)) {
            assertFalse(d(emptyList(), ago, flag = false))
            assertFalse(d(emptyList(), ago, speaking = true))
            assertFalse(d(emptyList(), ago, own = true))
            assertFalse(d(listOf(speech), ago, speaking = true))
            assertFalse(d(listOf(OtherPlayback.Config(5, 4)), ago, flag = false))
        }
        assertFalse(OtherPlayback.musicFlagIsOwnTail(-1L))
        assertTrue(OtherPlayback.musicFlagIsOwnTail(0L))
        assertFalse(OtherPlayback.musicFlagIsOwnTail(OtherPlayback.MUSIC_FLAG_TAIL_MS))
    }

    @Test fun defaultKeepsOldBehaviour() {
        assertTrue(OtherPlayback.detect(emptyList(), ownPlayer = false, ownSpeaking = false, musicActive = true))
    }

    @Test fun wiringPassesTheTimeSinceOwnEnd() {
        val f = listOf("src/main/java/ir/dastyar/agent/MediaFocus.kt", "app/src/main/java/ir/dastyar/agent/MediaFocus.kt").map(::File).first { it.exists() }
        val src = f.readText()
        assertTrue(src.contains("ownEndedAgoMs = if (ended > 0 && now >= ended) now - ended else -1L"))
    }
}
