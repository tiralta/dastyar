package ir.dastyar.agent

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.32.54 §152 (gate 52803287879 API 35 [upgrade]): a clarifying question on a request that owed nothing is not a failed turn. */
class Policy23253Test {
    private val questions = listOf(
        "پیامی برای فرستادن پیدا نکردم، منظورت کدوم پیامه؟", "منظورت چیه؟", "می‌خوای پیام بفرستم؟", "به کی پیام بدم؟",
        "کدوم برنامه رو می‌گی؟", "چه پیامی؟ برای کی؟", "می‌خوای تلگرام رو باز کنم؟", "ببخش، دقیقاً چی می‌خوای؟",
        "منظورت همون به‌روزرسانی دیروزه؟", "اسم مخاطب چیه؟", "می‌خوای یادآوری بذارم؟", "کدوم عکس؟", "برای چه ساعتی؟",
        "یعنی پیام بنویسم؟ به کی؟", "این رو گفتی که چیزی انجام بدم؟", "می‌خوای براش زنگ بزنم؟", "کدوم گفت‌وگو؟ ",
        "منظورت پیام‌های واتس‌اپه؟", "چی رو باز کنم؟", "فقط داری خبر می‌دی یا کاری لازم داری؟", "Do you want me to send it?", "کدوم یکی؟ …؟")
    private val notQuestions = listOf(
        "پیامی پیدا نکردم.", "انجام نشد.", "نتونستم.", "فرستادم.", "حله.", "منظورت رو نفهمیدم", "باز شد.", "کاری نکردم؛ بگو چی می‌خوای.")

    @Test fun questionOnStatementIsSuccess() {
        assertTrue(questions.size >= 20)
        for (q in questions) assertTrue("«$q»", ToolOutcome.clarifies(false, q, false, true))
    }
    @Test fun nonQuestionsStayFailures() { for (q in notQuestions) assertFalse("«$q»", ToolOutcome.clarifies(false, q, false, true)) }
    @Test fun neverWhenSomethingWasOwedOrDone() {
        for (q in questions) {
            assertFalse(ToolOutcome.clarifies(false, q, true, true))   // a phone action ran
            assertFalse(ToolOutcome.clarifies(false, q, false, false)) // a clause was owed (order)
            assertFalse(ToolOutcome.clarifies(true, q, false, true))   // already success: unchanged path
        }
    }
    @Test fun wiring() {
        val src = File("src/main/java/ir/dastyar/agent/AgentRunner.kt").readText()
        assertTrue(src.contains("ToolOutcome.clarifies(claimed, msg, phoneActions, taskContract.clauses.isEmpty())"))
        assertTrue(src.contains("success = okTurn, tone"))
    }
}
