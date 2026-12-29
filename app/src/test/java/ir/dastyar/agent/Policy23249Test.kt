package ir.dastyar.agent

import ir.dastyar.agent.OutcomeContract.Knob
import ir.dastyar.agent.OutcomeContract.Target
import ir.dastyar.agent.OutcomeContract.Type
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.32.49 §148 — OutcomeContract v1 + EvidenceWatcher + ClaimLinter + planner critic + loop guard (roadmap v2 phase A, first item;
 * C-01 / RC-1, E-01, E-02, F-02, H-03, I-02). The table: ≥ 60 Persian requests, unknown types included, and the three Blolabel rules.
 */
class Policy23249Test {
    private val V = FinishGate.VERIFIED

    // ───────────────────────── the contract table (≥ 60 requests)

    private data class R(val text: String, val expect: String)

    /** compact signature: types (+knob/target, +item[/named]) in order */
    private fun sig(c: OutcomeContract.Contract): String = c.clauses.joinToString(" ") { cl ->
        cl.type.name + (cl.knob?.let { "/${it.name}/${cl.target}" } ?: "") + (cl.item?.let { "/$it" + (if (cl.name != null) "=${cl.name}" else "") } ?: "")
    }

    private val table = listOf(
        // SETTING — measurable values (Blolabel 1)
        R("روشنایی رو صد درصد کن", "SETTING/BRIGHTNESS/=100"),
        R("روشنایی صفحه رو بذار رو ۵۰", "SETTING/BRIGHTNESS/=50"),
        R("نور صفحه رو کم کن", "SETTING/BRIGHTNESS/down"),
        R("نور گوشی رو زیاد کن", "SETTING/BRIGHTNESS/up"),
        R("روشنایی رو حداکثر کن", "SETTING/BRIGHTNESS/max"),
        R("روشنایی رو صفر درصد کن", "SETTING/BRIGHTNESS/=0"),
        R("روشنایی رو ۳۰٪ کن", "SETTING/BRIGHTNESS/=30"),
        R("صفحه رو روشن تر کن روشناییشو", "SETTING/BRIGHTNESS/up"),
        R("صدا رو زیاد کن", "SETTING/VOLUME/up"),
        R("یه کم صدا رو زیاد کن", "SETTING/VOLUME/up"),
        R("صدای گوشی رو کم کن", "SETTING/VOLUME/down"),
        R("صدا رو قطع کن", "SETTING/VOLUME/off"),
        R("ولوم رو بذار رو ۷۰ درصد", "SETTING/VOLUME/=70"),
        R("صدای زنگ رو بیشتر کن", "SETTING/RING/up"),
        R("گوشی رو سایلنت کن", "SETTING/RING/off"),
        R("وای‌فای رو خاموش کن", "SETTING/WIFI/off"),
        R("وای فای رو روشن کن", "SETTING/WIFI/on"),
        R("وای فای رو روشن کن و بلوتوث رو خاموش کن", "SETTING/WIFI/on SETTING/BLUETOOTH/off"),
        R("بلوتوث رو وصل کن", "SETTING/BLUETOOTH/on"),
        R("حالت پرواز رو روشن کن", "SETTING/AIRPLANE/on"),
        R("دارک مود رو فعال کن", "SETTING/DARK/on"),
        R("حالت تاریک رو خاموش کن", "SETTING/DARK/off"),
        R("چرخش خودکار رو خاموش کن", "SETTING/ROTATION/off"),
        R("مزاحم نشوید رو روشن کن", "SETTING/DND/on"),
        R("لوکیشن رو روشن کن", "SETTING/LOCATION/on"),
        // not a setting order
        R("وای فای رو خاموش نکن", ""),
        R("روشنایی چنده؟", ""),
        R("چطوری روشنایی رو کم کنم؟", ""),
        R("چراغ قوه رو روشن کن", "ACTION"),
        // CREATE — before/after on the screen
        R("یه پوشه بساز", "CREATE/پوشه"),
        R("یه پوشه به اسم سفر بساز", "CREATE/پوشه=سفر"),
        R("یه پوشه به اسم «کارهای دانشگاه» درست کن", "CREATE/پوشه=کارهای دانشگاه"),
        R("یه فولدر جدید درست کن", "CREATE/پوشه"),
        R("یه یادداشت بساز", "CREATE/یادداشت"),
        R("یه یادداشت به اسم خرید بساز", "CREATE/یادداشت=خرید"),
        R("علی رو به مخاطبین اضافه کن", "CREATE/مخاطب"),
        R("یه گروه تو تلگرام بساز به اسم خانواده", "CREATE/گروه=خانواده"),
        R("یه چک لیست بساز", "CREATE/فهرست"),
        // DRAFT — write, do not send
        R("پیام رو برای علی بنویس ولی نفرست", "DRAFT"),
        R("یه پیام آماده کن ولی نفرستش", "DRAFT"),
        R("متن رو تو واتساپ تایپ کن ولی ارسال نکن", "DRAFT"),
        // ACTION — unknown goal types never end on a bare «yes»
        R("تلگرام رو باز کن", "ACTION"),
        R("اینو درست کن", "ACTION"),
        R("تنظیمات رو باز کن", "ACTION"),
        R("برو تو تنظیمات", "ACTION"),
        R("کش اینستا رو پاک کن", "ACTION"),
        R("اپ دیجی کالا رو نصب کن", "ACTION"),
        R("اسکرین شات بگیر", "ACTION"),
        R("نوتیفیکیشن ها رو پاک کن", "ACTION"),
        R("حافظه گوشی رو خالی کن", "ACTION"),
        R("این پست رو لایک کن", "ACTION"),
        R("یه یادآور بساز", "ACTION"),
        // INFO / chat / calls — nothing to prove on the phone (calls keep ClaimGuard §45)
        R("یه جوک بگو", ""),
        R("یه شعر بنویس", ""),
        R("ساعت چنده؟", ""),
        R("سلام", ""),
        R("این متن رو ترجمه کن", ""),
        R("به علی زنگ بزن", ""),
        R("میتونی روشنایی رو کم کنی؟", ""),
        // legacy rows (§118 / §146 / §147) — the same goals as before, now clauses of the one contract
        R("این آهنگ رو دانلود کن", "DOWNLOAD"),
        R("آهنگ شاد بذار", "PLAY"),
        R("این ویدیو رو ادیت کن", "EDIT ARTIFACT"),
        R("یک ویدیو تبلیغاتی بساز", "EDIT ARTIFACT"),
        R("عکس رو ذخیره کن", "SAVE ARTIFACT"),
        R("به مامان پیام بده که دیر میام", "SEND"),
        R("فقط صفحه رو باز کن", "OPEN_ONLY"),
        R("دانلودش کن و پخشش کن", "DOWNLOAD PLAY"),
    )

    @Test fun contractTable() {
        assertTrue("≥ 60 requests", table.size >= 60)
        val bad = table.mapNotNull { r -> sig(OutcomeContract.of(r.text)).let { if (it != r.expect) "«${r.text}» → «$it» (want «${r.expect}»)" else null } }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
        // the legacy goals are exactly GoalGate's (moved onto the contract, not re-read)
        for (r in table) assertEquals(r.text, GoalGate.of(r.text).required, OutcomeContract.of(r.text).goals.required)
        // unknown types: every order that no row knows needs something
        assertTrue(table.filter { it.expect == "ACTION" }.size >= 10)
    }

    // ───────────────────────── helpers

    private fun view(tools: List<Pair<String, String>>, before: Map<Knob, Int> = emptyMap(), after: Map<Knob, Int>? = null, sigs: List<Int> = emptyList(),
                     first: Set<String>? = null, last: Set<String>? = null) = OutcomeContract.View(GoalGate.Evidence(tools, 0L), before, after, sigs, first, last)

    private fun decide(req: String, reply: String, v: OutcomeContract.View, rejects: Int = 0, success: Boolean = true): OutcomeContract.Decision {
        val c = OutcomeContract.withClaims(OutcomeContract.of(req), reply)
        val judge = ClaimLinter.completes(reply) || (success && v.ev.tools.any { it.first !in OutcomeContract.NON_ACTIONS })
        return OutcomeContract.decide(c, v, success, judge, rejects)
    }

    // ───────────────────────── Blolabel 1: measure the value, never screen similarity

    @Test fun brightnessValueNotScreen() {
        val req = "روشنایی رو صد درصد کن"
        val acted = listOf("set_value" to "OK: اسلایدر روی ۱۰۰ خوانده شد", "global_action" to "$V پنل باز شد")
        // the screens look the same (identical signatures) — irrelevant: the measured value decides
        val sameScreen = listOf(7, 7)
        assertFalse(decide(req, "روشنایی رو صد درصد کردم", view(acted, mapOf(Knob.BRIGHTNESS to 0), mapOf(Knob.BRIGHTNESS to 0), sameScreen)).accepted)
        // even a changed screen and an «OK» slider read do not prove 100 % when the system value is 0 %
        assertFalse(decide(req, "انجام شد", view(acted, mapOf(Knob.BRIGHTNESS to 40), mapOf(Knob.BRIGHTNESS to 0), listOf(1, 2))).accepted)
        assertTrue(decide(req, "روشنایی رو صد درصد کردم", view(acted, mapOf(Knob.BRIGHTNESS to 0), mapOf(Knob.BRIGHTNESS to 100), sameScreen)).accepted)
        assertTrue(decide(req, "انجام شد", view(acted, mapOf(Knob.BRIGHTNESS to 0), mapOf(Knob.BRIGHTNESS to 93), sameScreen)).accepted)   // within ±10
        // and the reverse: 0 % asked, 100 % measured
        assertFalse(decide("روشنایی رو صفر درصد کن", "روشنایی صفر شد", view(acted, mapOf(Knob.BRIGHTNESS to 100), mapOf(Knob.BRIGHTNESS to 100), listOf(1, 2))).accepted)
        // the slider value the user sees is gamma, the stored value linear (BrightnessUtils)
        assertEquals(100, EvidenceWatcher.brightnessPercent(255)); assertEquals(0, EvidenceWatcher.brightnessPercent(1))
        assertTrue(EvidenceWatcher.brightnessPercent(128) in 80..92)
        assertTrue(EvidenceWatcher.brightnessPercent(10) in 15..35)
    }

    @Test fun valueTable() {
        val k = Knob.VOLUME
        assertEquals(true, OutcomeContract.valueMeets(k, Target.Percent(50), null, 57))
        assertEquals(false, OutcomeContract.valueMeets(k, Target.Percent(50), null, 70))
        assertEquals(true, OutcomeContract.valueMeets(k, Target.Max, null, 100))
        assertEquals(true, OutcomeContract.valueMeets(k, Target.Off, 60, 0))
        assertEquals(false, OutcomeContract.valueMeets(Knob.WIFI, Target.Off, 1, 1))
        assertEquals(true, OutcomeContract.valueMeets(Knob.WIFI, Target.On, 0, 1))
        assertEquals(null, OutcomeContract.valueMeets(k, Target.Up, 30, null))
        assertEquals(null, OutcomeContract.valueMeets(k, Target.Up, null, 60))   // no «before» ⇒ cannot tell an increase
        assertEquals(true, OutcomeContract.valueMeets(k, Target.Up, null, 100))  // already at the end
    }

    // ───────────────────────── Blolabel 2: compare before and after

    @Test fun beforeAfter() {
        val req = "صدا رو زیاد کن"
        val acted = listOf("media_control" to "صدا یک پله بالا رفت")
        assertFalse(decide(req, "صدا رو زیاد کردم", view(acted, mapOf(Knob.VOLUME to 40), mapOf(Knob.VOLUME to 40))).accepted)
        assertTrue(decide(req, "صدا رو زیاد کردم", view(acted, mapOf(Knob.VOLUME to 40), mapOf(Knob.VOLUME to 47))).accepted)
        assertFalse(decide("صدا رو کم کن", "کم شد", view(acted, mapOf(Knob.VOLUME to 40), mapOf(Knob.VOLUME to 47))).accepted)
        // a value that cannot be read: only the action's OWN verified/OK result counts
        assertFalse(decide(req, "صدا رو زیاد کردم", view(acted, mapOf(), null)).accepted)
        assertTrue(decide(req, "صدا رو زیاد کردم", view(listOf("set_value" to "OK: ۶۰"), mapOf(), null)).accepted)
        // a named item: it must appear on the screen AFTER and not have been there BEFORE
        val made = listOf("tap" to "تپ شد", "type_text" to "نوشته شد", "tap" to "تپ شد")
        val creq = "یه پوشه به اسم سفر بساز"
        assertTrue(decide(creq, "پوشه رو ساختم", view(made, sigs = listOf(1, 2, 3), first = setOf("دانلود", "تصاویر"), last = setOf("دانلود", "سفر", "تصاویر"))).accepted)
        assertFalse(decide(creq, "پوشه رو ساختم", view(made, sigs = listOf(1, 2, 3), first = setOf("سفر"), last = setOf("سفر"))).accepted)   // was already there
        assertFalse(decide(creq, "پوشه رو ساختم", view(made, sigs = listOf(1, 2, 3), first = setOf("دانلود"), last = setOf("دانلود"))).accepted)
        // unnamed: a successful action and a screen that changed
        assertTrue(decide("یه پوشه بساز", "پوشه ساخته شد", view(made, sigs = listOf(1, 2))).accepted)
        assertFalse(decide("یه پوشه بساز", "پوشه ساخته شد", view(made, sigs = listOf(1))).accepted)
    }

    // ───────────────────────── Blolabel 3: read the action's own result

    @Test fun ownResult() {
        val req = "کش اینستا رو پاک کن"
        // the screen changed, but every action failed by its own result ⇒ not done
        assertFalse(decide(req, "پاک شد", view(listOf("tap" to "خطا: المان پیدا نشد", "tap_xy" to "STALE: صفحه عوض شده"), sigs = listOf(1, 2))).accepted)
        assertTrue(decide("تلگرام رو باز کن", "باز شد", view(listOf("open_app" to "$V تلگرام باز شد"))).accepted)
        assertTrue(decide(req, "انجام شد", view(listOf("tap" to "تپ شد"), sigs = listOf(1, 2))).accepted)
        assertFalse(decide(req, "انجام شد", view(listOf("tap" to "تپ شد"), sigs = listOf(1, 1))).accepted)
    }

    // ───────────────────────── C-01: an unknown goal never ends on the model's bare «yes»

    @Test fun bareYesIsNotEvidence() {
        val req = "اینو درست کن"
        for (yes in listOf("باشه", "چشم!", "اوکی", "باشه، انجام شد.", "حله", "بله"))
            assertTrue(yes, ClaimLinter.bareYes(yes) || ClaimLinter.completes(yes))
        val d1 = decide(req, "باشه", view(emptyList()))
        assertEquals(FinishGate.Verdict.RETRY, d1.verdict)
        val d2 = decide(req, "باشه", view(emptyList()), rejects = 1)
        assertEquals(FinishGate.Verdict.DOWNGRADE, d2.verdict)
        val c = OutcomeContract.withClaims(OutcomeContract.of(req), "باشه")
        val honest = OutcomeContract.honest(c, d2, view(emptyList()))
        assertFalse(honest, ClaimLinter.completes(honest))
        assertTrue(honest.contains("هنوز کاری"))
        assertTrue(OutcomeContract.feedback(c, d1, view(emptyList())).contains("بله/باشه/انجام شد"))
        // honest answers and questions are never held
        for (t in listOf("نتونستم بازش کنم.", "کدوم برنامه؟", "این کار از دستم برنمیاد.", "یه سؤال: منظورت کدوم فایله؟"))
            assertFalse(t, ClaimLinter.completes(t))
        // a chat request: a poem with success=true is not a claim about the phone
        assertTrue(decide("یه شعر بنویس", "باد می‌آید و برگ‌ها می‌رقصند", view(emptyList())).accepted)
    }

    @Test fun settingClaimWithoutActionIsHeld() {
        // «وای‌فای خاموش شد» with nothing done and the value still on
        val d = decide("وای فای رو خاموش کن", "وای فای خاموش شد", view(emptyList(), mapOf(Knob.WIFI to 1), mapOf(Knob.WIFI to 1)))
        assertFalse(d.accepted)
        val c = OutcomeContract.of("وای فای رو خاموش کن")
        val h = OutcomeContract.honest(c, d.copy(verdict = FinishGate.Verdict.DOWNGRADE), view(emptyList(), mapOf(Knob.WIFI to 1), mapOf(Knob.WIFI to 1)))
        assertTrue(h, h.contains("وای‌فای الان روشن"))
        assertTrue(decide("وای فای رو خاموش کن", "وای فای خاموش شد", view(listOf("tap" to "تپ شد"), mapOf(Knob.WIFI to 1), mapOf(Knob.WIFI to 0))).accepted)
    }

    // ───────────────────────── ClaimLinter

    @Test fun claimTable() {
        val none = OutcomeContract.of("سلام")
        fun types(reply: String, c: OutcomeContract.Contract = none) = ClaimLinter.claims(reply, c).map { it.type }
        assertEquals(listOf(Type.SEND), types("پیام رو فرستادم"))
        assertEquals(listOf(Type.DOWNLOAD), types("فایل دانلود شد ولی پخش نشد"))
        assertEquals(listOf(Type.PLAY), types("آهنگ داره پخش میشه"))
        assertEquals(listOf(Type.SETTING), types("روشنایی رو صد درصد کردم"))
        assertEquals(Target.Percent(100), ClaimLinter.claims("روشنایی رو صد درصد کردم", none).single().target)
        assertEquals(listOf(Type.CREATE), types("پوشه رو ساختم"))
        assertEquals(emptyList<Type>(), types("نفرستادم، اول بگو به کی"))
        assertEquals(emptyList<Type>(), types("بفرستمش؟"))
        assertEquals(emptyList<Type>(), types("ویدیو رو ساختم"))   // media stays with §147 (GoalGate.withClaim ⇒ ARTIFACT)
        // the claim's value falls back to the request's target
        val req = OutcomeContract.of("روشنایی رو ۵۰ درصد کن")
        assertEquals(Target.Percent(50), ClaimLinter.claims("روشنایی رو تنظیم کردم", req).single().target)
        // a made video claim still goes through ARTIFACT
        assertTrue(Type.ARTIFACT in OutcomeContract.withClaims(none, "ویدیو رو ساختم").types)
    }

    @Test fun refusedSendClaim() {
        val req = "پیام رو برای علی بنویس ولی نفرست"
        val typed = listOf("type_text" to "نوشته شد")
        assertTrue(decide(req, "متن رو نوشتم، نفرستادم.", view(typed)).accepted)
        val d = decide(req, "پیام رو فرستادم", view(typed + ("tap" to "تپ شد")))
        assertFalse(d.accepted)
        assertTrue(d.unmet.any { it.clause.type == Type.SEND_REFUSED })
        assertFalse(decide(req, "پیش‌نویس آماده‌ست، انجام شد", view(emptyList())).accepted)   // nothing typed
    }

    @Test fun sayLint() {
        for (s in listOf("پیام رو فرستادم", "انجام شد", "روشنایی رو صد کردم", "فایل ذخیره شد")) assertTrue(s, ClaimLinter.blocksSay(s))
        for (s in listOf("این کار رو می‌کنم: یه ویدیوی ریتمیک پونزده ثانیه‌ای از سه تا کلیپ می‌سازم، برش‌ها روی ضرب آهنگ، صدای کلیپ‌ها قطع، با فیلتر گرم و فلش روی ضرب‌های قوی، عمودی.", "باشه، الان تلگرامو باز می‌کنم", "یه لحظه صبر کن", "دارم دنبال فایل می‌گردم", "نتونستم پیداش کنم")) assertFalse(s, ClaimLinter.blocksSay(s))
    }

    // ───────────────────────── legacy rows behave as before (E-01, E-02, F-02)

    @Test fun legacyUnchanged() {
        // E-02: a saved video is not a made one (§147) — through the contract
        val saved = listOf("camera" to "$V ویدیو ضبط و ذخیره شد", "tap" to "تپ انجام شد")
        assertEquals(FinishGate.Verdict.RETRY, decide("یک ویدیو تبلیغاتی بساز", "ویدیو رو ساختم", view(saved)).verdict)
        assertTrue(decide("یک ویدیو تبلیغاتی بساز", "ساختم", view(saved + (GoalGate.EDIT_TOOL to "$V ویدیوی ویرایش‌شده ذخیره شد") +
            (ArtifactCheck.TOOL to "ARTIFACT_NEW: x"))).accepted)
        // E-01: the same video again
        assertFalse(decide("این ویدیو رو ادیت کن", "ادیت کردم", view(listOf("tap" to "ok", GoalGate.EDIT_TOOL to "SAME_AS_SOURCE: same bytes"))).accepted)
        // F-02: a verified download is accepted
        assertTrue(decide("این آهنگ رو دانلود کن", "دانلود شد", view(listOf("download_file" to "$V فایل دانلود شد: f3"))).accepted)
        assertFalse(decide("این آهنگ رو دانلود کن", "دانلود شد", view(listOf("open_url" to "$V صفحه باز شد"))).accepted)
        // the legacy honest sentence is kept word for word
        val c = OutcomeContract.of("این آهنگ رو دانلود کن")
        val ev = view(listOf("open_url" to "$V صفحه باز شد"))
        val d = OutcomeContract.decide(c, ev, true, true, 1)
        assertEquals(GoalGate.honest(listOf(GoalGate.Goal.DOWNLOAD), c.goals, ev.ev, request = c.request), OutcomeContract.honest(c, d, ev))
        // a claim the user did not ask for is checked too («دانلود شد» on a plain open request)
        assertFalse(decide("فقط صفحه رو باز کن", "دانلود شد", view(listOf("open_url" to "$V صفحه باز شد"))).accepted)
    }

    // ───────────────────────── outcome report: codes and numbers, no speech text

    @Test fun reportHasNoSpeech() {
        val req = "روشنایی رو صد درصد کن"; val reply = "روشنایی رو صد درصد کردم عزیزم"
        val c = OutcomeContract.withClaims(OutcomeContract.of(req), reply)
        val v = view(listOf("set_value" to "OK"), mapOf(Knob.BRIGHTNESS to 20), mapOf(Knob.BRIGHTNESS to 0), listOf(1, 1))
        val d = OutcomeContract.decide(c, v, true, true, 0)
        val r = OutcomeContract.report(c, d, v, "finish")
        assertTrue(r, r.contains("verdict=RETRY") && r.contains("SETTING") && r.contains("BRIGHTNESS:20->0"))
        for (w in listOf("روشنایی", "عزیزم", "درصد", "کن")) assertFalse(r, r.contains(w))
    }

    @Test fun notes() {
        assertTrue(OutcomeContract.note(OutcomeContract.of("روشنایی رو صد درصد کن")).contains("شباهت صفحه شاهد نیست"))
        assertTrue(OutcomeContract.note(OutcomeContract.of("اینو درست کن")).contains("ناشناخته"))
        assertEquals("", OutcomeContract.note(OutcomeContract.of("این آهنگ رو دانلود کن")))   // legacy note stays GoalGate.note
    }

    // ───────────────────────── I-02 / H-03: loop guard (report R:26T165459Z)

    @Test fun loopReplay() {
        val g = LoopGuard()
        val screen = 42
        fun tap(x: Int, y: Int) = g.check(LoopGuard.key("tap_xy", mapOf("x" to x, "y" to y), ""), screen).also { if (it == null) g.observe(screen) }
        // (150,820) (200,250) (900,950): no effect each time, then (150,250) twice
        assertEquals(null, tap(150, 820)); assertEquals(null, tap(200, 250)); assertEquals(null, tap(900, 950))
        assertEquals(null, tap(150, 250))
        // four blind taps on the same unchanged screen ⇒ the next one is stopped
        assertEquals(LoopGuard.Kind.BLIND, tap(150, 250))
        assertEquals(1, g.loops)
        // the same tap twice with no effect ⇒ the third is stopped
        val h = LoopGuard()
        val k = LoopGuard.key("tap_xy", mapOf("x" to 151, "y" to 249), "")
        assertEquals(null, h.check(k, 1)); h.observe(1)
        assertEquals(null, h.check(k, 1)); h.observe(1)
        assertEquals(LoopGuard.Kind.SAME, h.check(LoopGuard.key("tap_xy", mapOf("x" to 155, "y" to 245), ""), 1))
        // a tap that changes the screen is never a loop
        val ok = LoopGuard()
        for (s in 1..6) { assertEquals(null, ok.check(k, s)); ok.observe(s + 1) }
        assertTrue(LoopGuard.text(LoopGuard.Kind.SAME).contains("ask_user"))
        assertTrue(LoopGuard.STOP_TEXT.endsWith("؟"))
        assertEquals(null, LoopGuard.key("type_text", emptyMap(), "x"))
    }

    // ───────────────────────── planner critic (§144 plans)

    @Test fun criticParseAndApply() {
        assertEquals(PlanCritic.V.OK, PlanCritic.parse("{\"v\":\"ok\"}").v)
        assertEquals(PlanCritic.V.OK, PlanCritic.parse(null).v)
        assertEquals(PlanCritic.V.OK, PlanCritic.parse("not json").v)
        val fix = PlanCritic.parse("```json\n{\"v\":\"fix\",\"why\":\"کاربر ۳۰ ثانیه گفت\",\"fix\":\"طول ۳۰ ثانیه\"}\n```")
        assertEquals(PlanCritic.V.FIX, fix.v); assertEquals("طول ۳۰ ثانیه", fix.fix)
        val ask = PlanCritic.parse("{\"v\":\"ask\",\"why\":\"کدوم ویدیو معلوم نیست\",\"q\":\"همون ویدیوی دیروز رو ادیت کنم؟\"}")
        assertEquals(PlanCritic.V.ASK, ask.v)
        assertEquals(PlanCritic.V.OK, PlanCritic.parse("{\"v\":\"ask\",\"why\":\"x\"}").v)   // a question without q never blocks
        val plan = "SAY: این کار رو می‌کنم: …\nstyle beat 15 s"
        assertEquals(plan, PlanCritic.apply(plan, PlanCritic.parse("{\"v\":\"ok\"}")))
        assertTrue(PlanCritic.apply(plan, fix).contains("اصلاح: طول ۳۰ ثانیه"))
        val asked = PlanCritic.apply(plan, ask)
        assertTrue(asked.startsWith("ASK: همون ویدیوی دیروز رو ادیت کنم؟")); assertTrue(asked.contains("ask_user"))
        val p = PlanCritic.prompt("یه ویدیوی ۳۰ ثانیه‌ای بساز", plan)
        assertTrue(p.contains("۳۰ ثانیه") && p.contains("\"v\":\"ok\"") && p.contains("ریسک واقعی"))
    }

    // ───────────────────────── EvidenceWatcher

    @Test fun watcher() {
        val w = EvidenceWatcher()
        w.start(mapOf(Knob.BRIGHTNESS to 30))
        w.see(1, listOf("Download", "Pictures")); w.see(1, listOf("Download")); w.see(2, listOf("Download", "سفر"))
        w.measured(mapOf(Knob.BRIGHTNESS to 100))
        val v = w.view(GoalGate.Evidence(emptyList(), 0L))
        assertEquals(listOf(1, 2), v.sigs); assertTrue(v.screenChanged)
        assertEquals(30, v.before[Knob.BRIGHTNESS]); assertEquals(100, v.after!![Knob.BRIGHTNESS])
        assertTrue("download" in v.firstLabels!! && "سفر" in v.lastLabels!!)
        w.start(emptyMap()); assertTrue(w.view(GoalGate.Evidence(emptyList(), 0L)).sigs.isEmpty())
    }

    // ───────────────────────── I-02: a statement never opens an app

    @Test fun statement_never_opens_an_app() {
        // run 52411893143 API 30 upgrade: the stored chat text «پیام بعد از به‌روزرسانی» made the model call open_app(name=پیام‌ها) and
        // Messages took the foreground. A statement is answered in words (or one question), never with a blind action.
        val no = listOf("پیام بعد از به‌روزرسانی", "این یک پیام آزمایشی است؛ فردا دوباره بهت سر می‌زنم.", "پیام دوم؛ بعداً بهت زنگ می‌زنم.",
            "هوا سرده", "پیام‌ها چیه؟", "تلگرام چطوره؟", "دیروز پیام دادم", "گالری عکسام قشنگه", "اینستاگرام رو دوست دارم",
            "فردا امتحان دارم")
        for (s in no) assertFalse(s, OutcomeContract.wantsApp(s))
        // a real order still opens: directly, as a step of a multi-step request, as a bare app name, or as the answer to its own question
        val yes = listOf("واتساپ رو باز کن", "پیام‌ها رو باز کن", "پیام‌ها رو باز کنی؟", "میتونی پیام‌ها رو باز کنی؟", "وارد اینستا شو",
            "تو واتساپ به سعید پیام بده", "به سارا تو تلگرام بگو رسیدم", "تو واتساپ برای مامان بنویس دیر میام", "تو تلگرام به علی بگو دیر میام",
            "پیام‌هامو ببین", "برو اینستاگرام", "open Telegram", "تلگرام رو اجرا کن", "آره", "بله", "باشه", "حتماً", "ok")
        for (s in yes) assertTrue(s, OutcomeContract.wantsApp(s))
        // the answer to «باز کنم؟» arrives as a second line of the task text (AgentRunner.taskText) — the guard reads both
        assertTrue(OutcomeContract.wantsApp("پیام بعد از به‌روزرسانی\nآره"))
        assertFalse(OutcomeContract.wantsApp("پیام بعد از به‌روزرسانی\nنمی‌دونم"))
        // a bare app name is the request itself («تلگرام»، «گالری»، «تنظیمات»)
        assertTrue(OutcomeContract.namesApp("تلگرام", "تلگرام", "Telegram"))
        assertTrue(OutcomeContract.namesApp("گالری", "گالری", "Photos"))
        assertFalse(OutcomeContract.namesApp("پیام بعد از به‌روزرسانی", "پیام‌ها", "Messages"))
        // wiring: the guard sits in the one open_app path, before the app is launched, and reads the whole task's words
        val root = listOf("src/main/java/ir/dastyar/agent", "app/src/main/java/ir/dastyar/agent").map { java.io.File(it) }.firstOrNull { it.isDirectory }
        assertTrue("source dir not found", root != null)
        val x = java.io.File(root!!, "ActionExecutor.kt").readText()
        assertTrue(x.contains("!OutcomeContract.wantsApp(req)") && x.contains("OutcomeContract.namesApp(req, name, label)"))
        assertTrue(x.contains("val req = service.taskText()"))
        assertTrue(x.indexOf("!OutcomeContract.wantsApp(req)") < x.indexOf("service.startActivity(launch)"))
        val svc = java.io.File(root, "AgentService.kt").readText()
        assertTrue(svc.contains("fun taskText(): String"))
        // the same statement must not send either (run 52465983024 API 35 upgrade: «ارسال انجام نشد.»)
        val c = java.io.File(root, "CommActions.kt").readText()
        assertTrue(c.contains("!OutcomeContract.wantsSend(task)"))
        for (s in listOf("پیام بعد از به‌روزرسانی", "پیام دوم؛ بعداً بهت زنگ می‌زنم.", "پیام دادم", "پیام‌ها چیه؟")) assertFalse(s, OutcomeContract.wantsSend(s))
        for (s in listOf("به سارا پیام بده", "برای مامان بنویس دیر میام", "به علی بگو رسیدم", "اینو بفرست", "آره", "بله")) assertTrue(s, OutcomeContract.wantsSend(s))
    }

    // CR-20261229-02: a plain statement owes no SEND clause (run 52568083160 API 34: contract=SEND unmet → RETRY → «انجام نشد.»)
    @Test fun statement_owes_no_send_clause() {
        for (s in listOf("پیام بعد از به‌روزرسانی", "پیام دوم؛ بعداً بهت زنگ می‌زنم.", "پیام دادم")) assertTrue(s, OutcomeContract.of(s).clauses.none { it.type == OutcomeContract.Type.SEND })
        for (s in listOf("به سارا پیام بده", "اینو بفرست")) assertTrue(s, OutcomeContract.of(s).clauses.any { it.type == OutcomeContract.Type.SEND })
    }

    // ───────────────────────── CR-20261229-01 / TS-20261229-01: one general command-vs-statement classifier (≥ 30 polite/indirect rows)

    @Test fun command_vs_statement_table() {
        val requests = listOf(
            "میشه برای مامان بفرستی؟",
            "میخوام به علی پیام بدم",
            "اینستا رو بالا بیاری",
            "میشه به سارا پیام بدی",
            "لطفا برای بابا بنویسی دیر میام",
            "میتونی اینستاگرام رو باز کنی؟",
            "میخوام برم تو تلگرام ببینم",
            "اون عکسو بفرستی برای علی؟",
            "میشه یه آهنگ پخش کنی",
            "می‌خوام به مریم بگم رسیدم",
            "باید به مامان زنگ بزنم و پیام بدم",
            "میتونی واتساپ رو بیاری بالا؟",
            "دوست دارم به رضا پیام بدم",
            "به سارا بگو رسیدم",
            "واتساپ رو باز کن",
            "تو تلگرام به سارا بگو سلام",
            "برای مامان بفرست",
            "آره",
            "بله",
            "باشه",
            "میشه صداشو زیاد کنی؟",
            "ممکنه این فایلو برام بفرستی",
            "بذار به علی پیام بدم",
            "پیام‌ها رو باز کنی؟",
            "وارد اینستا شو",
            "میخوام یه پیام برای حسین بنویسم",
            "میتونی به دوستم پیام بدی",
            "لطفا تلگرام رو باز کن",
            "میشه برام بخونی",
            "می‌خواستم به مادرم پیام بدم")
        for (s in requests) {
            assertTrue("isRequest/wantsApp: $s", OutcomeContract.wantsApp(s))
            if (listOf("پیام", "بگ", "بنویس", "بفرست").any { s.contains(it) }) assertTrue("wantsSend: $s", OutcomeContract.wantsSend(s))
        }
        val statements = listOf(
            "پیام بعد از به‌روزرسانی",
            "این یک پیام آزمایشی است؛ فردا دوباره بهت سر می‌زنم.",
            "پیام دوم؛ بعداً بهت زنگ می‌زنم.",
            "هوا سرده",
            "پیام‌ها چیه؟",
            "تلگرام چطوره؟",
            "دیروز پیام دادم",
            "گالری عکسام قشنگه",
            "اینستاگرام رو دوست دارم",
            "فردا امتحان دارم",
            "علی دیشب پیام داد",
            "تو خیلی بدی",
            "مامان گفت میاد",
            "واتساپ دیشب قطع بود",
            "من گم شدم",
            "پیامک رسید",
            "سارا رفته بود تلگرام",
            "دیروز به علی زنگ زدم",
            "این برنامه خوبیه")
        for (s in statements) {
            assertFalse("wantsApp: $s", OutcomeContract.wantsApp(s))
            assertFalse("wantsSend: $s", OutcomeContract.wantsSend(s))
        }
        assertTrue(requests.size >= 30 && statements.size >= 15)
        // yes/no after a question, with the first line a statement
        assertTrue(OutcomeContract.wantsApp("اینستا\nآره"))
        assertTrue(OutcomeContract.wantsSend("میخوام به علی پیام بدم\nآره"))
    }

    // ───────────────────────── wiring (sources): one decision point, helpers outside runInner

    @Test fun wiring() {
        val root = listOf("src/main/java/ir/dastyar/agent", "app/src/main/java/ir/dastyar/agent").map { java.io.File(it) }.firstOrNull { it.isDirectory } ?: error("source dir not found")
        val a = java.io.File(root, "AgentRunner.kt").readText()
        assertTrue(a.contains("OutcomeContract.decide(contract, v, claimed, judgeFresh, goalRejects)"))
        assertFalse("GoalGate.decide is no longer called directly", a.contains("GoalGate.decide("))
        assertTrue(a.contains("Reporter.problem(\"outcome\""))
        assertTrue(a.contains("loopCheck(call, state, memOn)") && a.contains("outcomeSee(state)") && a.contains("sayClaims(st)"))
        val inner = a.substringAfter("fun runInner(").substringBefore("\n    private ")
        assertFalse(inner.contains("EvidenceProbe.read"))
        val x = java.io.File(root, "ActionExecutor.kt").readText()
        assertTrue(x.contains("planCritic(m.request, out, answers.isEmpty())") && x.contains("criticDone = false"))
        assertTrue(Tools.HANDS_RULE.contains("§148"))
    }
}
