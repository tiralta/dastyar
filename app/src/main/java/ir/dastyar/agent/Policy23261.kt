package ir.dastyar.agent

import kotlin.math.sqrt

/**
 * 2.32.61 §159 — the background-audio LEVEL rule measures sound, not transport dropouts.
 *
 * Root cause of the API 30 madahi_lock1 failure (gate 53032333845, att. 1 on 6b95d4e; same item red in earlier gates): the capture of a
 * continuous chant ran 13.9 s to «silence» and never closed as background audio. [BackgroundAudio] (§83) needs level depth (p90/p10 of
 * the 20 ms frame RMS over 3 s) < 3. The API 30 emulator mic inserts a run of ≈ 14 ms of exact digital zeros every ≈ 53–61 ms (§140;
 * 25 % of the samples); a 20 ms frame holds 0…14 ms of it, so its RMS is scaled by 0.55…1 at random. Offline on the dumped capture
 * (turn_all.wav, 13.94 s, 547 sliding 3 s windows): raw frame RMS ⇒ median depth 3.39, 22/547 windows pass (< 3); RMS over the sound
 * only ⇒ median depth 2.24, 522/547 pass; loud fraction identical (0.95). So the rule only worked when the dropouts happened to align.
 * Rule (one decision point, [DigitalGap.activeRms]): the frame RMS fed to [BackgroundAudio] leaves out exact-zero runs of
 * [DigitalGap.MIN_RUN]…[DigitalGap.MAX_RUN] samples — the same runs §140 removes before every voiceprint and the STT. A frame with
 * fewer than [MIN_ACTIVE] samples left gives 0.0 (a frame that is only dropout is not sound). A microphone with no such runs gives
 * exactly the old RMS; thresholds ([BackgroundAudio.LOUD_FRAC], MAX_DEPTH), the voice check and every other consumer of the RMS are unchanged.
 */
const val MIN_ACTIVE = 16

fun DigitalGap.activeRms(buf: ShortArray, n: Int, minRun: Int = MIN_RUN, maxRun: Int = MAX_RUN): Double {
    var sum = 0.0; var cnt = 0; var i = 0
    while (i < n) {
        if (buf[i].toInt() != 0) { val v = buf[i].toDouble(); sum += v * v; cnt++; i++; continue }
        var j = i
        while (j < n && buf[j].toInt() == 0) j++
        val len = j - i
        if (len !in minRun..maxRun) cnt += len
        i = j
    }
    return if (cnt < MIN_ACTIVE) 0.0 else sqrt(sum / cnt)
}
