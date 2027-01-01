package ir.dastyar.agent

/**
 * 2.32.62 §160 (TS-20261230-01, owner D-008 option 2): when §109 cut a capture to the owner's part because other voices were in it, the cut
 * can clip the tail (or head) of the owner's sentence, and the single-model transcript of the narrow span has no independent witness.
 * The model now gets BOTH spans in ONE call: part 1 = the owner-only span (§143), a short non-silent separator, part 2 = the whole kept
 * capture. The prompt says which is which and asks for the main speaker's one complete sentence, written once. No keyword or intent rule
 * is involved: the model decides from the audio itself which words belong to the main speaker.
 */
object Policy23260 {
    const val RATE = 16000
    /** 600 ms separator (16 kHz mono 16-bit = 32 bytes/ms). */
    const val GAP_MS = 600
    /** Model input ceiling: a combined clip longer than this falls back to the owner span alone (latency, SttPolicy deadlines). */
    const val MAX_TOTAL_MS = 24_000

    /** Low-level non-zero separator (alternating ±2): DigitalGap only strips exact zeros and SttTrim only trims the ends. */
    fun separator(ms: Int = GAP_MS): ByteArray {
        val n = ms * RATE / 1000
        val b = ByteArray(n * 2)
        for (i in 0 until n) { val v = if (i % 2 == 0) 2 else -2; b[2 * i] = (v and 0xff).toByte(); b[2 * i + 1] = ((v shr 8) and 0xff).toByte() }
        return b
    }

    /** The two-part STT input, or null when the plain [owner]/[pcm] input must be used (no other voices, no narrower span, too long). */
    fun twoPart(pcm: ByteArray, owner: ByteArray?, otherVoices: Boolean): ByteArray? {
        if (!otherVoices || owner == null || owner.isEmpty() || owner.size >= pcm.size) return null
        val sep = separator()
        val total = owner.size + sep.size + pcm.size
        if (total / 32 > MAX_TOTAL_MS) return null
        return owner + sep + pcm
    }

    const val RULE = " The audio has TWO parts separated by a short hiss: part 1 is the main speaker's part only (it may have its start or end cut" +
        " off), part 2 is the fuller recording of the same moment and also holds background voices. Write ONE transcript, once: the main" +
        " speaker's complete sentence. Use part 2 only to recover the main speaker's own words that part 1 cut off; never write the" +
        " background voices' words and never repeat the sentence twice."

    fun rule(twoPart: Boolean): String = if (twoPart) RULE else ""
}
