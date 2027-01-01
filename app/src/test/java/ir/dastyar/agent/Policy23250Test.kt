package ir.dastyar.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.32.50 §149: on a multi-voice capture the cloud STT model that writes only the main speaker goes first (BLOCKER TS-20261230-01). */
class Policy23250Test {
    private val root = listOf(java.io.File("src/main/java/ir/dastyar/agent"), java.io.File("app/src/main/java/ir/dastyar/agent")).first { it.isDirectory }
    private fun src(name: String) = java.io.File(root, name).readText()

    private val f35 = "gemini-3.5-flash-lite"
    private val f31 = "gemini-3.1-flash-lite"
    private val lat = "gemini-flash-lite-latest"

    /** plan (after the latency order), usable chain, otherVoices → expected plan */
    private val table = listOf(
        // the failing runs: 3.5 was faster lately, so it went first and wrote the background talker
        Triple(listOf(f35, f31), listOf(f35, f31, lat), true) to listOf(f31, f35),
        // the passing runs: 3.1 already first — unchanged
        Triple(listOf(f31, f35), listOf(f35, f31, lat), true) to listOf(f31, f35),
        // single voice: the latency order is kept, whatever it is
        Triple(listOf(f35, f31), listOf(f35, f31, lat), false) to listOf(f35, f31),
        Triple(listOf(f31, f35), listOf(f35, f31, lat), false) to listOf(f31, f35),
        // owner picked 3.1 as quick model: chain 3.1 ← latest
        Triple(listOf(lat, f31), listOf(f31, lat), true) to listOf(f31, lat),
        // the faithful model is in 429 cooldown (not usable): nothing to put first, nothing changes
        Triple(listOf(f35, lat), listOf(f35, lat), true) to listOf(f35, lat),
        // only one usable model (hedge plan repeats it)
        Triple(listOf(f35, f35), listOf(f35), true) to listOf(f35, f35),
        Triple(listOf(f31, f31), listOf(f31), true) to listOf(f31, f31),
        // the faithful model is usable but outside the two-model plan (owner picked latest + 3.5 first): it is brought in, plan keeps its size
        Triple(listOf(f35, lat), listOf(f35, lat, f31), true) to listOf(f31, f35),
        // empty plan stays empty (caller throws the quota error)
        Triple(emptyList<String>(), emptyList<String>(), true) to emptyList(),
    )

    @Test fun order_table() {
        for ((inp, want) in table) {
            val (plan, usable, other) = inp
            assertEquals("plan=$plan usable=$usable other=$other", want, MainSpeakerRoute.order(plan, usable, other))
        }
    }

    @Test fun order_never_drops_the_first_choice_on_a_single_voice() {
        val models = listOf(f35, f31, lat)
        for (a in models) for (b in models) {
            val p = listOf(a, b)
            assertEquals(p, MainSpeakerRoute.order(p, models, false))
            val o = MainSpeakerRoute.order(p, models, true)
            assertEquals("same size", p.size, o.size)
            assertTrue("multi-voice: a faithful model first when one is usable ($p → $o)", MainSpeakerRoute.faithful(o[0]))
        }
    }

    @Test fun faithful_reads_paths_too() {
        assertTrue(MainSpeakerRoute.faithful(f31))
        assertTrue(MainSpeakerRoute.faithful("gemini:$f31"))
        assertTrue(MainSpeakerRoute.faithful("gemini:$f31+hedge(2000ms)"))
        assertFalse(MainSpeakerRoute.faithful(f35))
        assertFalse(MainSpeakerRoute.faithful("gemini:$f35"))
        assertFalse("the -latest alias wrote the background talker too (run 52440232756 att.2)", MainSpeakerRoute.faithful(lat))
    }

    @Test fun must_wait_only_for_a_non_faithful_answer_on_multi_voice() {
        assertTrue(MainSpeakerRoute.mustWait(f35, true, listOf(f31, f35)))
        assertTrue(MainSpeakerRoute.mustWait(lat, true, listOf(f31, f35, lat)))
        assertFalse("the faithful model itself never waits", MainSpeakerRoute.mustWait(f31, true, listOf(f31, f35)))
        assertFalse("single voice: first answer wins as before", MainSpeakerRoute.mustWait(f35, false, listOf(f31, f35)))
        assertFalse("no faithful model in the request: nothing to wait for", MainSpeakerRoute.mustWait(f35, true, listOf(f35, lat)))
        assertTrue("grace is bounded (≤ 8 s)", MainSpeakerRoute.GRACE_MS in 1000L..8000L)
    }

    @Test fun grace_waits_for_the_slow_faithful_model_but_stays_inside_the_deadline() {
        val limit = SttPolicy.deadlineMs(3777)
        // API 30 §109 failure: other model answered 5.3 s after start, faithful one still running ⇒ it is still waited for
        assertTrue(MainSpeakerRoute.graceMs(5300, limit) >= 3000L)
        assertEquals(MainSpeakerRoute.GRACE_MS, MainSpeakerRoute.graceMs(2000, limit))
        // never past the request deadline minus 1.5 s; never negative
        for (e in listOf(0L, 1000L, 4000L, 8000L, 9000L, limit - 1500, limit, limit + 5000)) {
            val g = MainSpeakerRoute.graceMs(e, limit)
            assertTrue(g in 0L..MainSpeakerRoute.GRACE_MS)
            assertTrue(e + g <= maxOf(e, limit - 1500))
        }
        assertEquals(0L, MainSpeakerRoute.graceMs(limit, limit))
    }

    @Test fun backup_is_not_a_repeat_of_the_plan() {
        assertEquals(listOf(lat), MainSpeakerRoute.backup(listOf(lat), listOf(f31, f35)))
        assertEquals(emptyList<String>(), MainSpeakerRoute.backup(listOf(f31), listOf(f31, f35)))
    }

    @Test fun second_opinion_model() {
        // multi-voice and first was 3.5: the second opinion goes to the faithful model
        assertEquals(f31, MainSpeakerRoute.secondModel(listOf(f35, f31, lat), f35, true))
        // single voice: unchanged §102 pick (first other model)
        assertEquals(f31, MainSpeakerRoute.secondModel(listOf(f35, f31, lat), f35, false))
        assertEquals(f35, MainSpeakerRoute.secondModel(listOf(f35, f31, lat), f31, false))
        // multi-voice and first already faithful: the plain pick (another model), never the same model
        assertEquals(f35, MainSpeakerRoute.secondModel(listOf(f35, f31, lat), f31, true))
        assertEquals(null, MainSpeakerRoute.secondModel(listOf(f31), f31, true))
    }

    @Test fun wiring() {
        val g = src("GeminiClient.kt")
        assertTrue("transcribeInContext passes the §109 flag", g.contains("structured = true, otherVoices = req.otherVoices"))
        assertTrue("hedge plan goes through MainSpeakerRoute.order", g.contains("MainSpeakerRoute.order(byLatency, usableModels, otherVoices)"))
        assertTrue("a non-faithful answer waits", g.contains("MainSpeakerRoute.mustWait(m, otherVoices, all)"))
        assertTrue("faithful failures release the wait", g.contains("faithfulGone.complete(Unit)"))
        assertTrue("second opinion", g.contains("MainSpeakerRoute.secondModel("))
        assertTrue("diag line for CI", g.contains("other voices (§149): main-speaker model first"))
        assertTrue("wait is bounded by the request deadline", g.contains("MainSpeakerRoute.graceMs(System.currentTimeMillis() - tStart, if (blank) limit else baseLimit, blank)") && g.contains("val baseLimit = SttPolicy.deadlineMs(audioMs)"))
        val a = src("AgentService.kt")
        assertTrue("the §109 flag still reaches the STT request", a.contains("otherVoices = heard.otherVoices"))
    }
}
