package ir.dastyar.agent

/**
 * 2.32.55 §153 (gate 52817513439 API 30 owner_bg_lock1): §109 kept 0–5500 ms of a capture whose owner part ended near 3.7 s; §143 already
 * cut the STT input to the owner's part (0–3800 ms) but the speaker check still scored the whole kept range, whose last 1.8 s is the other
 * voice → score 0.30 < reject 0.33 → the OWNER's command was ignored ("other voice", session ended quiet). The voice check must hear the
 * same owner-only part as the STT: when other voices were cut out and a narrower owner span exists, that span is the voice-check input.
 */
object Policy23254 {
    /** Voice-check audio: the owner-only span when §109 saw other voices and §143 narrowed the audio; otherwise the whole [pcm]. */
    fun voiceInput(pcm: ByteArray, sttPcm: ByteArray?, otherVoices: Boolean): ByteArray =
        if (otherVoices && sttPcm != null && sttPcm.isNotEmpty() && sttPcm.size < pcm.size) sttPcm else pcm
}
