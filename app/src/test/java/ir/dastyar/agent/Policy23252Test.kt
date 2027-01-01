package ir.dastyar.agent

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.32.53 §151 (gate 52785201038 API 30 [upgrade]): a statement («پیام بعد از به‌روزرسانی») got «انجام نشد.» because the gate's own
 * `finish پذیرفته نشد…` note was read as a FAILED phone action. The note is not an action; only a real failed tool may turn a finish into a failure.
 */
class Policy23252Test {
    private val note = "finish پذیرفته نشد: کاربر «پیام بعد از به‌روزرسانی» خواسته و هنوز شاهدِ «ارسال» در همین کار نیست."

    private val replies = listOf(
        "منظورت چیه؟ می‌خوای پیام بفرستم؟", "باشه، بگو به کی پیام بدم.", "نمی‌دونم منظورت چیه، می‌شه بیشتر بگی؟",
        "پیام بعد از به‌روزرسانی رسید و همه‌چیز سر جاشه.", "یه پیام بعد از به‌روزرسانی ثبت شد؟ بگو چی لازم داری.",
        "الان چیزی نفرستادم، بگو دقیقاً چی می‌خوای.", "حله، کاری نکردم؛ اگه لازمه دستور بده.", "چشم.", "اوکی، منتظرم.",
        "سلام! چطور کمکت کنم؟", "این فقط یه جمله بود، کاری لازم نیست.", "به‌روزرسانی انجام شده و داده‌هات سالمه.",
        "می‌خوای به کسی پیام بدم؟", "متوجه شدم.", "چه پیامی؟ برای کی؟", "فعلاً هیچ کاری نخواستی.", "تلگرام رو باز کنم؟",
        "باشه، هر وقت خواستی بگو.", "پیامی ارسال نشد چون دستوری نبود.", "همه‌چیز بعد از به‌روزرسانی درسته.", "بفرما، در خدمتم.",
        "ببخش، منظورت رو درست نفهمیدم.", "نسخهٔ تازه نصب شده.")

    @Test fun rejectionNoteIsNotAnAction() {
        assertEquals("", ToolOutcome.lastAction(emptyList(), listOf("finish" to note)))
        assertEquals("", ToolOutcome.lastAction(listOf("finish" to note), emptyList()))
        assertEquals("", ToolOutcome.lastAction(listOf("say" to "باشه"), listOf("finish" to note)))
    }

    @Test fun statementAnswerIsNeverTurnedIntoFailure() {
        assertTrue(replies.size >= 20)
        val last = ToolOutcome.lastAction(emptyList(), listOf("finish" to note))
        for (r in replies) assertNull("«$r» must pass untouched", ToolOutcome.finish(true, r, "", last.takeIf { it.isNotBlank() }))
    }

    @Test fun realFailedActionStillWins() {
        val failed = "NOT_FOUND: دکمه‌ی ارسال پیدا نشد"
        val last = ToolOutcome.lastAction(emptyList(), listOf("tap" to failed, "finish" to note))
        assertEquals(failed, last)
        val out = ToolOutcome.finish(true, "فرستادم.", "", last)
        assertNotNull(out)
        assertEquals(false, out!!.third)
        val last2 = ToolOutcome.lastAction(listOf("tap" to "ok: tapped", "finish" to note), listOf("tap" to failed))
        assertNull(ToolOutcome.finish(true, "انجام شد.", "", last2))
    }

    @Test fun wiring() {
        val src = File("src/main/java/ir/dastyar/agent/AgentRunner.kt").readText()
        assertTrue("finish must take its last action from ToolOutcome.lastAction", src.contains("ToolOutcome.lastAction("))
        assertTrue(!src.contains("val lastAct = (results.filter"))
    }
}
