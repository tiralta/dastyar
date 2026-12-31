package ir.dastyar.agent

/**
 * 2.32.50 §149 (BLOCKER TS-20261230-01, docs/specs/policy-rules.md §149): which cloud STT model hears a capture that has other people
 * talking in it (§109 cut ⇒ [AudioCapture.Result.otherVoices]).
 *
 * Root cause of the API 30 §109 «STT gets the owner text» flake (15 API 30 attempts, 2026-12-25 … 12-29, table in §149): the audio sent to
 * STT was the same in passing and failing runs (sent.wav level histograms: 20–24 % of 20 ms frames ≥ 8 dB under the owner in every run), and
 * the transcript followed the MODEL that answered first. [SttLatency.order] puts whichever quick model was faster lately first, so the model
 * changed from run to run:
 *  - gemini-3.5-flash-lite (and its alias gemini-flash-lite-latest) wrote the background talker in every known failure (7 of 7: «روزنامه صبا
 *    رو باز کن…», «لوتوس آی سی ال بلوزه… آخر هفته», «روزم بذار», …) and mixed both voices in the one pass it had («لوس آنجلس روبرهاموگو. ساعت چنده؟»);
 *  - gemini-3.1-flash-lite wrote the owner every time it answered («ساعت چند است؟», runs 52499722240, 52585447947).
 * The «main speaker only» prompt (§124, [MainSpeaker]) is the same for both; only one model follows it.
 *
 * Rule (general, not per sentence or app): on a multi-voice capture the models measured to follow [MainSpeaker.RULE] go first, and an answer
 * from any other model (a hedge that came back sooner) waits up to [GRACE_MS] for the faithful model before it is used. A single-voice
 * capture keeps the latency order unchanged. When no faithful model is usable (quota, outage), nothing waits.
 */
object MainSpeakerRoute {
    /** Models measured to transcribe only the main speaker on the §109 two-voice capture (re-measured by every gate's §109 check). */
    val FAITHFUL: Set<String> = setOf("gemini-3.1-flash-lite")

    /** How long a non-faithful model's answer on a multi-voice capture waits for the faithful model (it is used after that). */
    const val GRACE_MS = 6000L

    /**
     * Wait left for the faithful model once another model has answered, [elapsedMs] after the request started and under the request's
     * overall [limitMs]. 2.32.51: gate 52719086071 (API 30, 13:40) measured gemini-3.1-flash-lite still silent 5.3 s after its request
     * (hedge at 2.0 s, the other model answered at 5.3 s), so 2.5 s of grace gave the wrong voice's text; the wait is now up to [GRACE_MS]
     * but always leaves 1.5 s before the request's own deadline so the turn never ends in «no answer».
     */
    fun graceMs(elapsedMs: Long, limitMs: Long): Long = (limitMs - elapsedMs - 1500L).coerceIn(0L, GRACE_MS)

    /**
     * 2.32.58 §156 (gate 52882230344 API 30 owner_bg_lock1): the faithful model was still silent 9 s in (emulator network), the other model
     * answered with an EMPTY text for the voiced 5 s clip and that blank was used («chars=0») ⇒ no command. A blank answer from a non-faithful
     * model on a multi-voice capture is not a transcript: it keeps waiting for the faithful model, and the request's deadline for such a
     * capture is longer by [FAITHFUL_EXTRA_MS] (only while a faithful model is in the request).
     */
    const val FAITHFUL_EXTRA_MS = 4000L

    fun deadlineMs(baseMs: Long, otherVoices: Boolean, requestModels: List<String>): Long =
        if (otherVoices && requestModels.any { faithful(it) }) baseMs + FAITHFUL_EXTRA_MS else baseMs

    /** Wait for the faithful model after a [blank] answer: everything left before [limitMs] (minus 1.5 s), not just [GRACE_MS]. */
    fun graceMs(elapsedMs: Long, limitMs: Long, blank: Boolean): Long =
        if (blank) (limitMs - elapsedMs - 1500L).coerceAtLeast(0L) else graceMs(elapsedMs, limitMs)

    private val TEXT_FIELD = Regex("\"text\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")

    /** Is the raw STT answer (plain text or the structured JSON of [SttContext]) empty of any words? */
    fun blankAnswer(raw: String?): Boolean {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return true
        val m = TEXT_FIELD.find(s) ?: return false
        return m.groupValues[1].isBlank()
    }

    fun faithful(model: String): Boolean = model.removePrefix("gemini:").substringBefore('+').trim() in FAITHFUL

    /**
     * The hedge plan for one STT request. [plan] is [SttPolicy.hedgePlan] after the latency order, [usable] the usable quick chain.
     * Multi-voice: a faithful model goes first (taken from [usable] when the two-model plan left it out), the rest keep their order.
     */
    fun order(plan: List<String>, usable: List<String>, otherVoices: Boolean): List<String> {
        if (!otherVoices || plan.isEmpty()) return plan
        if (faithful(plan[0])) return plan
        val f = plan.firstOrNull { faithful(it) } ?: usable.firstOrNull { faithful(it) } ?: return plan
        return (listOf(f) + plan.filter { it != f }).take(plan.size)
    }

    /** The backup models after [plan] ([SttPolicy.backup] of the usable chain), without the ones [plan] already holds. */
    fun backup(backup: List<String>, plan: List<String>): List<String> = backup.filter { it !in plan }

    /** Must [model]'s answer wait for the faithful model? Only on a multi-voice capture, for a non-faithful model, while one is in the request. */
    fun mustWait(model: String, otherVoices: Boolean, requestModels: List<String>): Boolean =
        otherVoices && !faithful(model) && requestModels.any { faithful(it) }

    /** Model for the §102 second opinion: on a multi-voice capture a faithful model other than the first, else the plain pick. */
    fun secondModel(usable: List<String>, firstModel: String, otherVoices: Boolean): String? {
        if (otherVoices) usable.firstOrNull { it != firstModel && faithful(it) }?.let { return it }
        return SttSecondOpinion.pickModel(usable, firstModel)
    }
}
