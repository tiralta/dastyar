package ir.dastyar.agent

/**
 * 2.32.49 §148 (docs/specs/policy-rules.md §148, table test Policy23249Test) — OutcomeContract v1 + EvidenceWatcher + ClaimLinter,
 * the planner critic and a simple loop guard. Roadmap v2 phase A, first item; closes the shared root cause RC-1 («the model both does the
 * work and judges its own success; the safety net exists only for listed goal types»: §118 → §127 → §146 → §147, one patch each).
 *
 * One table instead of one patch per incident:
 *  - [OutcomeContract.of] reads the request ONCE into clauses. The §118 / §146 / §147 readers (GoalGate, EditCheck, ArtifactCheck) are rows
 *    of the table; new rows: SETTING (a measurable phone value), CREATE (a named or unnamed item), DRAFT (write but do not send) and ACTION —
 *    every order that no row recognises. An unknown goal type is never «nothing required»: it needs a real action whose own result was
 *    a success AND a visible effect (a verified result or a screen that changed). A bare «بله / باشه / انجام شد» proves nothing.
 *  - [EvidenceWatcher] is what the app itself saw: the tools' own results, the phone's values before the task and at the claim (brightness,
 *    volume, Wi-Fi, …), and the screen signatures/labels along the task. Three rules from the Blolabel review of ExecDroid:
 *    (1) measure the VALUE, never screen similarity (brightness 100 % and 0 % screens were 0.997 similar); (2) compare BEFORE and AFTER;
 *    (3) read the action's OWN result.
 *  - [ClaimLinter] reads what Velora is about to say (finish message + speech, a text answer, a `say` line): every completion claim in it
 *    («فرستادم»، «روشنایی رو صد کردم»، «پوشه ساخته شد»، a bare «باشه») becomes a clause that needs the same evidence. Reference: Coati's
 *    VerifyLoop (claim-vs-evidence audit before the answer leaves).
 * Pure (no Android types). Android side: [EvidenceProbe] (values), AgentRunner (wiring), ActionExecutor (critic call).
 */
object OutcomeText {
    private val punct = Regex("[.،,!؟?:;«»\"()\\[\\]{}…]")
    private val ws = Regex("\\s+")
    /** normalized, padded with spaces, Latin digits, «٪/%» ⇒ « درصد », «آ» ⇒ «ا» */
    fun n(s: String): String = " " + FaDigits.toLatin(FaText.norm(s)).lowercase().replace('آ', 'ا')
        .replace("٪", " درصد ").replace("%", " درصد ").replace(punct, " ").replace(ws, " ").trim() + " "

    private val numWords = listOf("صد" to 100, "نود" to 90, "هشتاد" to 80, "هفتاد" to 70, "شصت" to 60, "پنجاه" to 50, "چهل" to 40, "سی" to 30,
        "بیست" to 20, "ده" to 10, "صفر" to 0, "نصف" to 50, "نیمه" to 50)
    /** «صد درصد» ⇒ «100 درصد», «پنجاه درصد» ⇒ «50 درصد» (only before «درصد»; «صد» alone stays a word) */
    fun numbers(t: String): String {
        var s = t
        for ((w, v) in numWords) s = s.replace(" $w درصد ", " $v درصد ")
        s = s.replace(" نصفش ", " 50 درصد ").replace(" نصف ", " 50 درصد ").replace(" نیمه ", " 50 درصد ")
        return s
    }
}

object OutcomeContract {
    // ───────────────────────────── the table: types, knobs, targets

    enum class Type(val fa: String) {
        // rows read by the existing readers (§118 GoalGate, §146 EditCheck, §147 ArtifactCheck) — their proof is unchanged
        DOWNLOAD("دانلود"), PLAY("پخش"), SEND("ارسال"), SAVE("ذخیره"), OPEN_ONLY("باز کردن"), EDIT("ویرایش ویدیو"), ARTIFACT("فایل تازه"),
        // §148 rows
        SETTING("تنظیم گوشی"), CREATE("ساختن"), DRAFT("پیش‌نویس"), SEND_REFUSED("ارسال نخواسته"), ACTION("کار ناشناخته");
        val legacy: GoalGate.Goal? get() = GoalGate.Goal.values().firstOrNull { it.name == name }
    }

    /** a phone value the app reads itself (EvidenceProbe); percent knobs are 0–100, switches 0/1 */
    enum class Knob(val fa: String, val percent: Boolean) {
        BRIGHTNESS("روشنایی صفحه", true), VOLUME("صدای گوشی", true), RING("صدای زنگ", true), WIFI("وای‌فای", false),
        BLUETOOTH("بلوتوث", false), DND("حالت مزاحم نشوید", false), ROTATION("چرخش خودکار", false), AIRPLANE("حالت پرواز", false),
        LOCATION("موقعیت مکانی", false), DARK("حالت تاریک", false)
    }

    sealed class Target {
        data class Percent(val p: Int) : Target() { override fun toString() = "=$p" }
        object Max : Target(); object Min : Target(); object Up : Target(); object Down : Target()
        object On : Target(); object Off : Target(); object Changed : Target()
        override fun toString(): String = when (this) { is Percent -> "=$p"; Max -> "max"; Min -> "min"; Up -> "up"; Down -> "down"; On -> "on"; Off -> "off"; Changed -> "changed" }
    }

    enum class Source { REQUEST, CLAIM }

    data class Clause(val type: Type, val knob: Knob? = null, val target: Target? = null, val item: String? = null, val name: String? = null,
                      val source: Source = Source.REQUEST) {
        val key: String get() = "${type.name}:${knob?.name ?: ""}:${item ?: ""}"
        override fun toString(): String = type.name + (knob?.let { "($it${target ?: ""})" } ?: "") + (item?.let { "($it${if (name != null) " named" else ""})" } ?: "")
    }

    /** [goals] the §118/§146/§147 reading (unchanged); [clauses] every clause, legacy goals included, for the decision and the report */
    data class Contract(val request: String, val goals: GoalGate.Goals, val clauses: List<Clause>) {
        val types: Set<Type> get() = clauses.map { it.type }.toSet()
        /** clauses of the §148 rows (judged by [judge]); the legacy ones are judged by GoalGate exactly as before */
        val fresh: List<Clause> get() = clauses.filter { it.type.legacy == null }
        val isEmpty: Boolean get() = clauses.isEmpty()
    }

    private fun n(s: String) = OutcomeText.n(s)

    // ── knob words (specific before general: «صدای زنگ» before «صدا»)
    private val knobWords: List<Pair<Knob, Regex>> = listOf(
        Knob.BRIGHTNESS to Regex(" (روشنایی|روشنائی|روشناییش|روشناییشو|روشناییو|روشنایی رو|درخشندگی|brightness|نور صفحه|نور گوشی|نور نمایشگر|نورش|نورشو|نورو|نور)( |$)"),
        Knob.RING to Regex(" (صدای زنگ|صدای رینگ|زنگ گوشی|زنگ گوشیمو|رینگتون|ringer|سایلنت|silent|بی صدا|سکوت)( |$)"),
        Knob.VOLUME to Regex(" (صدا|صداش|صداشو|صدای گوشی|صدای موزیک|صدای اهنگ|صدای فیلم|صدای ویدیو|صدای مدیا|ولوم|ولومو|volume|بلندی صدا)( |$)"),
        Knob.WIFI to Regex(" (وای فای|وایفای|وای فایو|وایفایو|wifi|wi fi|وای فای رو)( |$)"),
        Knob.BLUETOOTH to Regex(" (بلوتوث|بلوتوس|بلوتوثو|bluetooth)( |$)"),
        Knob.DND to Regex(" (مزاحم نشوید|مزاحم نشو|do not disturb|dnd)( |$)"),
        Knob.ROTATION to Regex(" (چرخش خودکار|چرخش صفحه|اتو روتیت|auto rotate|rotation)( |$)"),
        Knob.AIRPLANE to Regex(" (حالت پرواز|حالت هواپیما|airplane|airplane mode|flight mode)( |$)"),
        Knob.LOCATION to Regex(" (لوکیشن|لوکیشنو|موقعیت مکانی|مکان یاب|جی پی اس|gps|location)( |$)"),
        Knob.DARK to Regex(" (حالت تاریک|حالت شب|دارک مود|دارک|تم تیره|تم تاریک|dark mode|night mode)( |$)"),
    )
    /** the torch is not the screen («نور چراغ قوه»): flashlight has its own verified tool */
    private val notKnob = Regex("(چراغ قوه|چراغقوه|فلش|flash|torch)")

    private val pct = Regex(" (\\d{1,3}) ?درصد ")
    private val onTo = Regex(" (روی|رو|تا|به|on|to) (\\d{1,3}) ")
    private val maxW = Regex(" (حداکثر|ماکزیمم|ماکسیمم|ماکس|تا ته|اخرش|اخر|فول|full|max|maximum|بیشترین|کامل)( |$)")
    private val minW = Regex(" (حداقل|مینیمم|کمترین|min|minimum)( |$)")
    private val upW = Regex(" (زیاد|زیادش|زیادتر|بیشتر|بیشترش|بالا|بالاتر|بلند|بلندتر|بلندش|افزایش|increase|up|روشنتر|روشن تر|پرنور|پر نور)( |$)")
    private val downW = Regex(" (کم|کمش|کمتر|کمترش|پایین|پایینتر|پایین تر|کاهش|اروم|ارومتر|اروم تر|اهسته|decrease|down|تاریکتر|تاریک تر|کم نور|کمنور)( |$)")
    private val onW = Regex(" (روشن|روشنش|فعال|فعالش|وصل|وصلش|on|enable|turn on)( |$)")
    private val offW = Regex(" (خاموش|خاموشش|غیرفعال|غیر فعال|قطع|قطعش|off|disable|turn off|mute|بی صدا|سایلنت|silent|سکوت)( |$)")
    /** «یه کم / یکم» is «a little», not «down» */
    private val aLittle = Regex(" (یه کم|یه کمی|یکم|یکمی|یک کم|یک کمی|کمی) ")
    /** a negated order in the clause («خاموشش نکن») */
    private val negOrder = Regex(" (نکن|نکنی|نکنید|نزن|نذار|نزار|نده|نفرست|نساز|نبند)( |$)")

    /** the target asked for this knob in this text (null = none said) */
    fun targetOf(knob: Knob, text: String): Target? {
        val t = OutcomeText.numbers(n(text).replace(aLittle, " "))
        if (knob.percent) {
            pct.find(t)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 0..100 }?.let { return Target.Percent(it) }
            onTo.find(t)?.groupValues?.get(2)?.toIntOrNull()?.takeIf { it in 0..100 }?.let { return Target.Percent(it) }
            if (maxW.containsMatchIn(t)) return Target.Max
            if (minW.containsMatchIn(t)) return Target.Min
            // «قطع / بی صدا / سایلنت» on a volume = 0; «روشن تر» = up
            if (upW.containsMatchIn(t)) return Target.Up
            if (downW.containsMatchIn(t)) return Target.Down
            if (offW.containsMatchIn(t)) return Target.Off
            if (onW.containsMatchIn(t) && knob != Knob.BRIGHTNESS) return Target.On
            return null
        }
        if (offW.containsMatchIn(t)) return Target.Off
        if (onW.containsMatchIn(t)) return Target.On
        return null
    }

    /** knobs named in the text, in order */
    fun knobsIn(text: String): List<Knob> {
        val t = n(text)
        if (notKnob.containsMatchIn(t)) return emptyList()
        val out = ArrayList<Knob>()
        for ((k, rx) in knobWords) if (rx.containsMatchIn(t)) out.add(k)
        // «صدای زنگ» also contains «صدا»: the specific knob wins
        if (Knob.RING in out) out.remove(Knob.VOLUME)
        // «روشن» inside «روشنایی» is the knob, «صفحه روشن» alone is not brightness
        return out
    }

    // ── create items
    private val items: List<Pair<String, Regex>> = listOf(
        "پوشه" to Regex(" (پوشه|پوشه ای|فولدر|folder)( |$)"),
        "یادداشت" to Regex(" (یادداشت|یادداشتی|نوت|note)( |$)"),
        "مخاطب" to Regex(" (مخاطب|مخاطبین|مخاطبا|کانتکت|contact)( |$)"),
        "پلی‌لیست" to Regex(" (پلی لیست|پلیلیست|playlist)( |$)"),
        "آلبوم" to Regex(" (البوم|album)( |$)"),
        "گروه" to Regex(" (گروه|گروهی|group)( |$)"),
        "کانال" to Regex(" (کانال|channel)( |$)"),
        "رویداد" to Regex(" (رویداد|ایونت|event|قرار ملاقات)( |$)"),
        "فهرست" to Regex(" (چک لیست|چکلیست|لیست خرید|فهرست خرید|تو دو|todo|to do)( |$)"),
    )
    private val createVerb = Regex(" (بساز|بسازی|بسازید|بسازین|بسازش|درست کن|درستش کن|درست بکن|ایجاد کن|ایجادش کن|اضافه کن|اضافش کن|اضافه اش کن|بزن|create|make|add|new)( |$)")
    /** reminders, alarms and timers have their own verified tools (§118 schedule_task / set_alarm) */
    private val scheduled = Regex("(یاداور|یادآور|یادم|ریمایندر|الارم|آلارم|تایمر|زنگ بزن|زنگ بزنه|بیدارم)")
    private val nameMark = Regex(" (به اسم|با اسم|به نام|با نام|اسمش رو|اسمشو|اسمش|named|called) (.+)")
    private val nameStop = setOf("بساز", "بسازی", "درست", "کن", "بکن", "بذار", "بزار", "ایجاد", "اضافه", "و", "رو", "را", "تو", "توی", "در", "بزن", "باشه", "بشه")
    private val quoted = Regex("«([^»]{1,40})»|\"([^\"]{1,40})\"")

    fun nameOf(raw: String): String? {
        quoted.find(raw)?.let { m -> return (m.groupValues[1].ifBlank { m.groupValues[2] }).trim().ifBlank { null } }
        val m = nameMark.find(n(raw)) ?: return null
        val words = m.groupValues[2].trim().split(' ').takeWhile { it !in nameStop }.take(3)
        return words.joinToString(" ").trim().ifBlank { null }
    }

    // ── orders, questions, information
    private val question = Regex(" (چطوری|چطور|چگونه|چجوری|چه جوری|چرا|کجا|کجاست|چی|چیه|چیست|چنده|چند|ایا|میتونی|می تونی|میشه|می شه|بلدی|how|why|what|where|can you)( |$)")
    /** an answer in words, not a change on the phone */
    private val info = Regex(" (بگو|بگید|بگین|بگی|توضیح|ترجمه|ترجمش|خلاصه|خلاصش|حساب کن|معنی|معنیش|تعریف کن|یاد بده|یادم بده|پیشنهاد بده|پیشنهاد کن|پیشنهادی|بخون|بخونش|بنویس|بنویسی|شعر|جوک|داستان|ایده|نظرت|نظر بده|فکر کن|tell|explain|translate|summarize|write)( |$)")
    /** calls and schedules have their own claim guard (ClaimGuard §45) */
    private val callWords = Regex("(زنگ|تماس|call|زمان بندی|زمانبندی)")
    private val orderTok = Regex("^(کن|بکن|کنید|کنین|کنش|بکنش|ب(زن|ذار|زار|ده|د|فرست|گیر|نداز|بند|بر|یار|ساز|خر|کش|چرخون|گرد|رس|پوش|بین|اور|زا)(ش|شو|شون|شونو|ید|ین|یدش|ینش)?|برو|بیا|open|turn|set|make|create|delete|send|play|enable|disable|close|remove|install|clear|press|tap)$")

    fun isQuestion(raw: String): Boolean = raw.trim().trimEnd('.', '!', ' ').let { it.endsWith("؟") || it.endsWith("?") } || question.containsMatchIn(n(raw))
    fun isOrder(raw: String): Boolean = n(raw).trim().split(' ').any { orderTok.matches(it) }

    /**
     * 2.32.49 §148 I-02: an app may be opened only when the request asks for it, an order («واتساپ رو باز کن»، «تو واتساپ به سعید
     * پیام بده») or an explicit open/look verb. A statement that merely names an app («پیام بعد از به‌روزرسانی», run 52411893143
     * API 30 upgrade) is not an order: opening Messages for it is a blind action, and the answer is words or one short question.
     */
    private val openVerb = Regex(" (بازش|باز کن|بازکن|باز کنی|بازش کن|بازش کنی|بازشو|برو|بریم|ببین|ببینم|نشونم|نشون|نشان|سر بزن|وارد|شو|اجرا کن|بیار|open|launch|show)( |$)")
    /** a task verb that needs the app (send/write/play/search/…): «به سارا تو تلگرام بگو رسیدم»، «تو واتساپ برای مامان بنویس» */
    private val taskVerb = Regex(" (بفرست|بفرستش|بگو|بگم|بگید|بنویس|بنویسم|بنویسید|بخون|پخش|بذار|بزار|بنداز|بگیر|بساز|پاک|حذف|ذخیره|دانلود|نصب|ارسال|سرچ|جستجو|send|write|play|search|delete|save|install)( |$)")
    /** an answer to a question the app just asked («باز کنم؟» → «آره»); the task text carries the original request too */
    private val yes = setOf("اره", "آره", "بله", "باشه", "حتما", "حتماً", "اوکی", "بلی", "درسته", "yes", "ok", "yep", "sure")
    fun isYes(raw: String): Boolean {
        val w = n(raw).trim().split(' ').filter { it.isNotBlank() }
        return w.size <= 3 && w.lastOrNull() in yes
    }
    /**
     * 2.32.49 §148 CR-20261229-01: ONE general command-vs-statement test instead of verb lists fitted to a few sentences.
     * A line is a request when it (a) is an order, (b) holds a 2nd-person action verb in the subjunctive («بفرستی؟»، «بیاری»، «باز کنی»),
     * or (c) holds a request/desire frame («میشه»، «میخوام»، «لطفا»، «باید») together with an action verb in any person («پیام بدم»).
     * Past-tense talk («پیام دادم»، «فرستاد») and descriptions never match: they have no frame and no subjunctive/imperative form.
     */
    private val subj2 = Regex(" (ب?فرست|بگو|بگ|بنویس|بخون|بذار|بزار|بگیر|بنداز|ببر|بیار|بزن|بساز|بخر|ببین|باز کن|بازش کن|بالا بیار|پایین بیار|پخش کن|ببند|پاک کن|حذف کن|ذخیره کن|دانلود کن|نصب کن|ارسال کن|سرچ کن|خاموش کن|روشن کن|زیاد کن|کم کن|بلند کن|اجرا کن|وارد شو|بکن)(ی|ید|ین)( |$)")
    private val subj1 = Regex(" (ب?فرست|بگ|بنویس|بخون|بذار|بزار|بگیر|بنداز|ببر|بیار|بزن|بساز|بخر|ببین|بد|باز کن|پخش کن|ببند|پاک کن|حذف کن|ذخیره کن|دانلود کن|نصب کن|ارسال کن|سرچ کن|خاموش کن|روشن کن|اجرا کن|وارد شو|بکن)(م|یم)( |$)")
    private val giveVerb = Regex(" بد(م|یم|ی|ید|ین)( |$)")
    private val reqFrame = Regex(" (میشه|می شه|میتونی|می تونی|میتونید|می تونید|میتونین|ممکنه|لطفا|خواهشا|میخوام|می خوام|میخواستم|می خواستم|میخوایم|می خوایم|دوست دارم|باید|بذار|بزار|اجازه بده|میتونم|می تونم|بلدی|میخوای|می خوای|لازمه|بهتره|خوبه)( |$)")
    fun isRequest(raw: String): Boolean {
        val t = n(raw)
        return isOrder(raw) || subj2.containsMatchIn(t) || (reqFrame.containsMatchIn(t) && (subj1.containsMatchIn(t) || giveVerb.containsMatchIn(t)))
    }
    fun wantsApp(raw: String): Boolean = raw.lines().any { l -> isYes(l) || isOrder(l) || isRequest(l) || openVerb.containsMatchIn(n(l)) || taskVerb.containsMatchIn(n(l)) }
    /** a send order: «به سارا پیام بده»، «بفرست»، «بنویس»، «بگو» — a statement that only says «پیام» is not one */
    private val sendVerb = Regex(" (بفرست|بفرستش|بفرستید|بفرستین|ارسال|ارسالش|پیام بده|پیام بدید|پیام بدین|پیام بدهید|بگو|بگم|بگید|بنویس|بنویسم|بنویسید|send|message)( |$)")
    fun wantsSend(raw: String): Boolean = raw.lines().any { l -> isYes(l) || isOrder(l) || isRequest(l) || sendVerb.containsMatchIn(n(l)) }

    /** the request is just the app's own name («تلگرام»، «گالری») */
    fun namesApp(raw: String, vararg names: String): Boolean {
        val t = n(raw).trim().trim('.', '!', '؟', '?')
        return names.any { it.isNotBlank() && t == n(it).trim() }
    }

    // ───────────────────────────── reading the request

    /** The contract of one request (and of the answer that continues it, when given together). Never throws. */
    fun of(request: String): Contract {
        val goals = try { GoalGate.of(request) } catch (_: Exception) { GoalGate.NONE }
        return of(request, goals)
    }

    fun of(request: String, goals: GoalGate.Goals): Contract {
        val clauses = ArrayList<Clause>()
        // 2.32.49 §148 CR-20261229-02: a SEND clause is owed only when the words are a send request/order (or a yes to one). A statement that
        // merely holds the noun «پیام» («پیام بعد از به‌روزرسانی», run 52568083160 API 34) owes nothing: no RETRY loop, no «انجام نشد.».
        val sendOwed = request.isBlank() || wantsSend(request) || GoalGate.Goal.SEND in goals.negated
        goals.required.forEach { g -> if (g != GoalGate.Goal.SEND || sendOwed) clauses.add(Clause(Type.valueOf(g.name))) }
        if (GoalGate.Goal.OPEN_ONLY in goals.wanted) clauses.add(Clause(Type.OPEN_ONLY))
        if (request.isBlank()) return Contract(request, goals, clauses)
        val q = isQuestion(request)
        val media = GoalGate.Goal.EDIT in goals.wanted || GoalGate.Goal.ARTIFACT in goals.wanted || EditCheck.isEditRequest(request)
        if (!q && !media) {
            // SETTING: one clause per «… و …» part that names a knob and a target
            for (part in (" " + n(request) + " ").split(" و ", " بعد ", " ولی ").map { it.trim() }.filter { it.isNotBlank() }) {
                if (negOrder.containsMatchIn(" $part ")) continue
                for (k in knobsIn(part)) targetOf(k, part)?.let { t -> if (clauses.none { it.knob == k }) clauses.add(Clause(Type.SETTING, k, t)) }
            }
            // CREATE: an item + a make/add verb, not a reminder/alarm, not media (ARTIFACT)
            val t = n(request)
            if (createVerb.containsMatchIn(t) && !scheduled.containsMatchIn(t) && !negOrder.containsMatchIn(t))
                items.firstOrNull { it.second.containsMatchIn(t) }?.let { (item, _) -> clauses.add(Clause(Type.CREATE, item = item, name = nameOf(request))) }
            // DRAFT: «بنویس / آماده کن … ولی نفرست» — the send was refused, the text is still wanted
            if (GoalGate.Goal.SEND in goals.negated && Regex(" (بنویس|بنویسش|تایپ|تایپش|اماده|اماده ش|پیش نویس|draft|type|write|پیام|پیامک|متن)( |$)").containsMatchIn(t))
                clauses.add(Clause(Type.DRAFT))
        }
        // ACTION: an order that no row recognised — never «nothing required»
        if (clauses.isEmpty() && !q && isOrder(request) && !info.containsMatchIn(n(request)) && !callWords.containsMatchIn(n(request)))
            clauses.add(Clause(Type.ACTION))
        return Contract(request, goals, clauses)
    }

    // ───────────────────────────── evidence view and judging one clause

    /**
     * What the app saw in this task. [before] values at the task start, [after] at the claim (null = not read), [sigs] distinct screen
     * signatures in order, [firstLabels]/[lastLabels] normalized labels of the first and the latest screen.
     */
    data class View(val ev: GoalGate.Evidence, val before: Map<Knob, Int> = emptyMap(), val after: Map<Knob, Int>? = null,
                    val sigs: List<Int> = emptyList(), val firstLabels: Set<String>? = null, val lastLabels: Set<String>? = null) {
        val screenChanged: Boolean get() = sigs.distinct().size >= 2
    }

    data class Judged(val clause: Clause, val ok: Boolean, val code: String)

    /** tools that change nothing on the phone (AgentRunner.readOnly + the gates' own looks) */
    val NON_ACTIONS = setOf("read_page", "say", "wait", "find_file", "remember", "forget", "find_beats", "app_memory", "edit_plan", "finish",
        "ask_user", "escalate", "list_tasks", "await_download", GoalGate.EDIT_TOOL, ArtifactCheck.TOOL)

    private fun ok(r: String) = ToolOutcome.success(r)
    private fun actions(v: View) = v.ev.tools.filter { (t, _) -> t !in NON_ACTIONS }
    private fun okActions(v: View) = actions(v).filter { (_, r) -> ok(r) }

    /** Tolerance of a percent value (brightness slider steps, volume steps of ~7 %). */
    const val PCT_TOL = 10
    /** «up/down» needs at least this change (a value already at the end counts as reached) */
    const val STEP_MIN = 3

    /** Blolabel 1 + 2: the measured value meets the target (null = cannot tell) */
    fun valueMeets(knob: Knob, target: Target, before: Int?, after: Int?): Boolean? {
        after ?: return null
        return when (target) {
            is Target.Percent -> if (knob.percent) kotlin.math.abs(after - target.p) <= PCT_TOL else (after > 0) == (target.p > 0)
            Target.Max -> if (knob.percent) after >= 95 else after == 1
            Target.Min -> if (knob.percent) after <= 5 else after == 0
            Target.Up -> if (after >= 99) true else before?.let { after >= it + STEP_MIN }
            Target.Down -> if (after <= 1) true else before?.let { after <= it - STEP_MIN }
            Target.On -> if (knob.percent) after > 5 else after == 1
            Target.Off -> if (knob.percent) after <= 5 else after == 0
            Target.Changed -> before?.let { after != it }
        }
    }

    private fun labelHas(labels: Set<String>?, name: String): Boolean {
        val nn = n(name).trim()
        return labels != null && nn.isNotBlank() && labels.any { it.contains(nn) }
    }

    /** One §148 clause against the evidence. Legacy clauses go through GoalGate (unchanged proof). */
    fun judge(c: Clause, v: View, goals: GoalGate.Goals = GoalGate.NONE): Judged {
        c.type.legacy?.let { g ->
            val sat = if (g == GoalGate.Goal.ARTIFACT) ArtifactCheck.proven(v.ev.tools, goals.artifact?.kind) else GoalGate.satisfied(g, v.ev)
            return Judged(c, sat, if (sat) "proven" else "missing")
        }
        return when (c.type) {
            Type.SETTING -> {
                val k = c.knob!!; val t = c.target ?: Target.Changed
                when (valueMeets(k, t, v.before[k], v.after?.get(k))) {
                    true -> Judged(c, true, "value ${v.after?.get(k)}")
                    false -> Judged(c, false, "value ${v.before[k] ?: "?"}->${v.after?.get(k)} want $t")
                    // unreadable value: only the action's own verified/OK result counts (never the screen's look)
                    null -> {
                        val own = actions(v).any { (tool, r) -> r.startsWith(FinishGate.VERIFIED) || (tool == "set_value" && r.startsWith("OK")) }
                        Judged(c, own, if (own) "unmeasured, own result ok" else "unmeasured")
                    }
                }
            }
            Type.CREATE -> {
                val acted = okActions(v).isNotEmpty()
                when {
                    !acted -> Judged(c, false, "no action")
                    c.name != null -> {
                        val now = labelHas(v.lastLabels, c.name); val was = labelHas(v.firstLabels, c.name)
                        Judged(c, now && !was, if (now && !was) "name appeared" else if (was) "name was already there" else "name not on screen")
                    }
                    else -> Judged(c, v.screenChanged, if (v.screenChanged) "screen changed" else "screen unchanged")
                }
            }
            Type.DRAFT -> {
                val typed = v.ev.tools.any { (t, r) -> (t == "type_text" || t == "send_message") && ok(r) }
                Judged(c, typed, if (typed) "typed" else "nothing typed")
            }
            Type.SEND_REFUSED -> Judged(c, false, "send claimed but refused")
            Type.ACTION -> {
                val acts = okActions(v)
                val verified = acts.any { (_, r) -> r.startsWith(FinishGate.VERIFIED) }
                when {
                    acts.isEmpty() -> Judged(c, false, if (actions(v).isEmpty()) "no action" else "actions failed")
                    verified || v.screenChanged -> Judged(c, true, if (verified) "verified result" else "screen changed")
                    else -> Judged(c, false, "no effect")
                }
            }
            else -> Judged(c, true, "-")
        }
    }

    // ───────────────────────────── claims and the decision

    /** The contract plus the clauses the reply claims (ClaimLinter) and the §147 claim check (GoalGate.withClaim). */
    fun withClaims(c: Contract, reply: String): Contract {
        if (reply.isBlank()) return c
        val goals = GoalGate.withClaim(c.goals, reply, c.request)
        val out = ArrayList(c.clauses)
        if (GoalGate.Goal.ARTIFACT in goals.wanted && out.none { it.type == Type.ARTIFACT } && GoalGate.Goal.ARTIFACT !in c.goals.wanted) out.add(Clause(Type.ARTIFACT, source = Source.CLAIM))
        // a claimed legacy goal («دانلود شد») is a CLAIM clause judged by its own GoalGate proof, even when the request asked for
        // nothing of the kind (also on an «open only» request); the request's own goals stay as GoalGate read them
        for (cl in ClaimLinter.claims(reply, c)) if (out.none { it.key == cl.key }) out.add(cl)
        return Contract(c.request, goals, out)
    }

    data class Decision(val verdict: FinishGate.Verdict, val legacyUnmet: List<GoalGate.Goal>, val unmet: List<Judged>, val judged: List<Judged>) {
        val accepted: Boolean get() = verdict == FinishGate.Verdict.ACCEPT
    }

    /**
     * The only decision point. [claimed] the model said success (finish success=true or a text answer); [judgeFresh] the §148 rows are
     * judged (the reply is a completion claim, or success was claimed after phone actions); [rejectedBefore] earlier holds in this task.
     * First miss ⇒ RETRY (the model is told what is missing), then DOWNGRADE (the honest sentence replaces the success sentence).
     */
    fun decide(c: Contract, v: View, claimed: Boolean, judgeFresh: Boolean, rejectedBefore: Int): Decision {
        val asked = if (claimed) GoalGate.unmet(c.goals, v.ev) else emptyList()
        val claimedLegacy = if (claimed || judgeFresh) c.clauses.filter { it.source == Source.CLAIM && it.type.legacy != null && it.type.legacy !in c.goals.required }
            .filter { !judge(it, v, c.goals).ok }.mapNotNull { it.type.legacy } else emptyList()
        val legacy = (asked + claimedLegacy).distinct()
        val judged = if (judgeFresh) c.fresh.map { judge(it, v, c.goals) } else emptyList()
        val unmetFresh = judged.filter { !it.ok }
        val unmet = legacy.map { g -> Judged(Clause(Type.valueOf(g.name)), false, "missing") } + unmetFresh
        if (unmet.isEmpty()) return Decision(FinishGate.Verdict.ACCEPT, emptyList(), emptyList(), judged)
        return Decision(if (rejectedBefore == 0) FinishGate.Verdict.RETRY else FinishGate.Verdict.DOWNGRADE, legacy, unmet, judged)
    }

    // ───────────────────────────── texts

    private fun fa(n: Int) = FaDigits.toFa(n)
    private fun want(k: Knob, t: Target): String = when (t) {
        is Target.Percent -> if (k.percent) "روی ${fa(t.p)} درصد" else if (t.p > 0) "روشن" else "خاموش"
        Target.Max -> "روی حداکثر"; Target.Min -> "روی حداقل"; Target.Up -> "بیشتر"; Target.Down -> "کمتر"
        Target.On -> "روشن"; Target.Off -> "خاموش"; Target.Changed -> "عوض"
    }
    private fun valueFa(k: Knob, x: Int?): String = when {
        x == null -> "نامعلوم"
        k.percent -> "${fa(x)} درصد"
        else -> if (x == 1) "روشن" else "خاموش"
    }

    /** What the model is told when its claim is held the first time (one line per unmet §148 clause; legacy lines from GoalGate). */
    fun feedback(c: Contract, d: Decision, v: View): String {
        val sb = StringBuilder()
        if (d.legacyUnmet.isNotEmpty()) sb.append(GoalGate.feedback(c.goals, d.legacyUnmet)).append(' ')
        else sb.append("finish پذیرفته نشد (قرارداد نتیجه §148): ادعای انجام کار شاهد ندارد. ")
        for (j in d.unmet.filter { it.clause.type.legacy == null }) {
            val cl = j.clause
            sb.append(when (cl.type) {
                Type.SETTING -> { val k = cl.knob!!; val t = cl.target ?: Target.Changed
                    "برای ${k.fa}: مقدار واقعی سیستم الان ${valueFa(k, v.after?.get(k))} است (اول کار ${valueFa(k, v.before[k])})؛ خواسته: ${want(k, t)}. شباهت صفحه شاهد نیست، برنامه خود مقدار را می‌خواند؛ مقدار را واقعاً عوض کن (اسلایدر با set_value، کلید با tap) و بعد finish کن؛ اگر نمی‌شود success=false. " }
                Type.CREATE -> "برای ساختن ${cl.item}${cl.name?.let { " «$it»" } ?: ""}: ${if (j.code == "no action") "هنوز اقدامی انجام نشده" else if (cl.name != null) "اسمش هنوز روی صفحه دیده نشده" else "اثری روی صفحه دیده نشده"}. کار را واقعاً تا ذخیره/تأیید انجام بده و نتیجه را روی صفحه ببین. "
                Type.DRAFT -> "برای پیش‌نویس: متن را با type_text در فیلد پیام بنویس و دکمه‌ی ارسال را نزن. "
                Type.SEND_REFUSED -> "کاربر گفته نفرست؛ نگو «فرستادم». فقط بگو متن آماده است و ارسال با خودش. "
                Type.ACTION -> "این درخواست نوع شناخته‌شده‌ای ندارد؛ پایان موفق فقط با اقدام واقعی که نتیجه‌اش موفق بوده و اثرش روی صفحه یا در نتیجه‌ی [تأییدشده] دیده شده پذیرفته است (${j.code}). «بله/باشه/انجام شد» خالی پذیرفته نیست. کار را انجام بده، یا اگر منظور کاربر روشن نیست با ask_user یک سؤال کوتاه با پیش‌فرض خودت بپرس، یا success=false و صادقانه بگو. "
                else -> ""
            })
        }
        sb.append("هرگز بی شاهد نگو انجام شد.")
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    /** The honest sentence after the second hold — never a success claim. Legacy goals keep their §118/§146/§147 sentences. */
    fun honest(c: Contract, d: Decision, v: View): String {
        if (d.legacyUnmet.isNotEmpty()) return GoalGate.honest(d.legacyUnmet, c.goals, v.ev, request = c.request)
        val j = d.unmet.firstOrNull() ?: return "مطمئن نیستم کامل انجام شده باشه؛ یه نگاه بنداز."
        val cl = j.clause
        return when (cl.type) {
            Type.SETTING -> { val k = cl.knob!!; val t = cl.target ?: Target.Changed; val now = v.after?.get(k)
                if (now == null) "نتونستم ${k.fa} رو بخونم که مطمئن بشم ${want(k, t)} شده؛ یه نگاه بنداز."
                else "${k.fa} الان ${valueFa(k, now)}ه؛ ${want(k, t)} نشد. دوباره امتحان کنم؟" }
            Type.CREATE -> if (j.code == "no action") "${cl.item} رو نساختم؛ هنوز کاری روی گوشی انجام ندادم. بسازمش؟"
                else "${cl.item}${cl.name?.let { " «$it»" } ?: ""} رو نساختم؛ نشونه‌ای ازش روی صفحه ندیدم. دوباره امتحان کنم؟"
            Type.DRAFT -> "متن پیام رو هنوز ننوشتم. بنویسمش و نفرستم؟"
            Type.SEND_REFUSED -> "طبق خواسته‌ت قرار نبود بفرستم؛ قبل از فرستادن خودت یه نگاه بنداز."
            Type.ACTION -> if (j.code == "no action") "هنوز کاری روی گوشی انجام ندادم؛ دقیق‌تر بگو چی کار کنم؟"
                else "مطمئن نیستم انجام شده باشه؛ اثری از کار روی گوشی ندیدم. یه نگاه بنداز، یا دوباره امتحان کنم؟"
            else -> "مطمئن نیستم کامل انجام شده باشه؛ یه نگاه بنداز."
        }
    }

    /** One line for the model's first look (only the §148 rows; the legacy note stays GoalGate.note). Empty when there is nothing to say. */
    fun note(c: Contract): String {
        val parts = c.fresh.mapNotNull { cl ->
            when (cl.type) {
                Type.SETTING -> "${cl.knob!!.fa} ${want(cl.knob, cl.target ?: Target.Changed)} (برنامه خود مقدار سیستم را قبل و بعد می‌خواند؛ شباهت صفحه شاهد نیست)"
                Type.CREATE -> "ساختن ${cl.item}${cl.name?.let { " «$it»" } ?: ""} (اسم/اثرش باید بعد از کار روی صفحه دیده شود)"
                Type.DRAFT -> "فقط نوشتن متن، بی ارسال"
                Type.ACTION -> "کار با نوع ناشناخته: پایان موفق فقط با اقدام واقعیِ موفق که اثرش دیده شده؛ «بله/انجام شد» خالی پذیرفته نیست؛ اگر منظور روشن نیست یک سؤال بپرس"
                else -> null
            }
        }
        return if (parts.isEmpty()) "" else "(قرارداد نتیجه §148: ${parts.joinToString("؛ ")}.)"
    }

    /** The `outcome` problem report body: types, verdict, codes and numbers only — never the reply or the request text. */
    fun report(c: Contract, d: Decision, v: View, where: String): String {
        val vals = c.clauses.mapNotNull { it.knob }.distinct().joinToString(",") { k -> "$k:${v.before[k] ?: "?"}->${v.after?.get(k) ?: "?"}" }
        return "where=$where verdict=${d.verdict} contract=${c.clauses.joinToString("+")} unmet=${d.unmet.joinToString("+") { "${it.clause.type}[${it.code.take(40)}]" }}" +
            " tools=${v.ev.tools.size} actions=${actions(v).size} sigs=${v.sigs.distinct().size}" + (if (vals.isNotBlank()) " values=$vals" else "")
    }
}

// ───────────────────────────────── ClaimLinter: what Velora is about to say

object ClaimLinter {
    private fun n(s: String) = OutcomeText.n(s)
    private val send = Regex(" (فرستادم|فرستادمش|فرستاده شد|فرستاده شده|ارسال شد|ارسال کردم|ارسالش کردم|پیام دادم|پیامش رو دادم|پیامشو دادم|sent)( |$)")
    private val download = Regex(" (دانلود شد|دانلود کردم|دانلودش کردم|دانلود شده|downloaded)( |$)")
    private val play = Regex(" (پخش شد|پخش کردم|پخشش کردم|داره پخش میشه|داره پخش می شه|در حال پخش|playing)( |$)")
    private val save = Regex(" (ذخیره شد|ذخیره کردم|ذخیرش کردم|ذخیره اش کردم|سیو شد|سیو کردم|saved)( |$)")
    private val made = Regex(" (ساختم|ساختمش|ساخته شد|ساخته شده|درست کردم|درستش کردم|ایجاد شد|ایجاد کردم|اضافه شد|اضافه کردم|اضافش کردم|created|added)( |$)")
    private val set = Regex(" (کردم|کردمش|شد|شده|گذاشتم|گذاشتمش|زدم|رسوندم|رسید|تنظیم کردم|تنظیم شد|set|turned)( |$)")
    private val generic = Regex(" (انجام شد|انجام دادم|انجامش دادم|تموم شد|تمومه|حله|اوکی شد|درست شد|عوض شد|عوض کردم|تنظیم شد|تنظیم کردم|done|finished|all set)( |$)")
    private val bare = setOf("باشه", "چشم", "حتما", "حتمن", "اوکی", "ok", "okay", "بله", "اره", "حله", "انجام", "شد", "الان", "رو", "یس", "yes", "sure",
        "بفرما", "بفرمایید", "اینم", "اینجا", "عزیزم", "جانم", "خب", "خوب", "دادم", "کردم")
    /** an honest negative or a question is not a completion claim */
    private val neg = Regex(" (نشد|نشده|نکردم|نفرستادم|نتونستم|نتوانستم|نمیتونم|نمی تونم|نیست|نبود|ندیدم|نزدم|نساختم|failed|couldn t|cannot)( |$)")

    /** an honest negative in the text («نتونستم»، «پیدا نکردم»، «نشد») */
    fun negative(text: String): Boolean = neg.containsMatchIn(n(text))

    /** The reply is only an affirmation («باشه.»، «چشم، انجام شد»، «Ok!») — the model's bare yes. */
    fun bareYes(reply: String): Boolean {
        val w = n(reply).trim().split(' ').filter { it.isNotBlank() }
        return w.isNotEmpty() && w.size <= 4 && w.all { it in bare }
    }

    /** The reply says something was done (a specific claim, a generic «انجام شد», or a bare yes); questions and honest negatives are not. */
    fun completes(reply: String): Boolean {
        if (reply.isBlank() || GoalGate.isQuestion(reply)) return false
        if (bareYes(reply)) return true
        val t = n(reply)
        val specific = send.containsMatchIn(t) || download.containsMatchIn(t) || play.containsMatchIn(t) || save.containsMatchIn(t) || made.containsMatchIn(t) ||
            (OutcomeContract.knobsIn(reply).isNotEmpty() && set.containsMatchIn(t))
        if (specific) return true
        return generic.containsMatchIn(t) && !neg.containsMatchIn(t)
    }

    /**
     * The clauses a reply claims, each checked like a request clause. A send claim when the user refused sending ⇒ SEND_REFUSED (never
     * accepted). Calls and schedules stay with ClaimGuard (§45); made/saved MEDIA stays with GoalGate.withClaim (§147).
     */
    fun claims(reply: String, c: OutcomeContract.Contract): List<OutcomeContract.Clause> {
        if (reply.isBlank() || GoalGate.isQuestion(reply)) return emptyList()
        val t = n(reply)
        val out = ArrayList<OutcomeContract.Clause>()
        val src = OutcomeContract.Source.CLAIM
        if (send.containsMatchIn(t)) out.add(OutcomeContract.Clause(if (GoalGate.Goal.SEND in c.goals.negated) OutcomeContract.Type.SEND_REFUSED else OutcomeContract.Type.SEND, source = src))
        if (download.containsMatchIn(t)) out.add(OutcomeContract.Clause(OutcomeContract.Type.DOWNLOAD, source = src))
        if (play.containsMatchIn(t)) out.add(OutcomeContract.Clause(OutcomeContract.Type.PLAY, source = src))
        if (save.containsMatchIn(t) && ArtifactCheck.claimedKind(reply) == null) out.add(OutcomeContract.Clause(OutcomeContract.Type.SAVE, source = src))
        // a setting claim: a knob + a set verb; the value comes from the claim, else from the request, else «changed»
        if (set.containsMatchIn(t)) for (k in OutcomeContract.knobsIn(reply)) {
            val tgt = OutcomeContract.targetOf(k, reply) ?: c.clauses.firstOrNull { it.knob == k }?.target ?: OutcomeContract.Target.Changed
            out.add(OutcomeContract.Clause(OutcomeContract.Type.SETTING, k, tgt, source = src))
        }
        // a made item that is not media («پوشه رو ساختم»)
        if (made.containsMatchIn(t) && ArtifactCheck.claimedKind(reply) == null && !MakeVideo.claimsMadeVideo(reply, c.request)) {
            val req = c.clauses.firstOrNull { it.type == OutcomeContract.Type.CREATE }
            val item = OutcomeContract.of(n(reply).replace(made, " ") + " بساز").clauses.firstOrNull { it.type == OutcomeContract.Type.CREATE }?.item
            if (item != null || req != null) out.add(OutcomeContract.Clause(OutcomeContract.Type.CREATE, item = item ?: req!!.item, name = req?.name, source = src))
        }
        return out.filter { cl -> !(cl.type == OutcomeContract.Type.SEND && neg.containsMatchIn(t) && !send.containsMatchIn(t)) }
    }

    /**
     * A `say` line is spoken while the work goes on («باشه، الان بازش می‌کنم»). A completion claim in it is said before any evidence exists,
     * so it is not spoken (the final answer passes the gate instead). True = do not speak this line.
     */
    fun blocksSay(line: String): Boolean {
        val t = n(line)
        if (t.isBlank() || GoalGate.isQuestion(line)) return false
        return send.containsMatchIn(t) || download.containsMatchIn(t) || save.containsMatchIn(t) || made.containsMatchIn(t) ||
            (generic.containsMatchIn(t) && !neg.containsMatchIn(t)) || (OutcomeContract.knobsIn(line).isNotEmpty() && set.containsMatchIn(t) && !neg.containsMatchIn(t))
    }
}

// ───────────────────────────────── EvidenceWatcher: what the app itself saw during the task

class EvidenceWatcher {
    private var before: Map<OutcomeContract.Knob, Int> = emptyMap()
    private val sigs = ArrayList<Int>()
    private var firstLabels: Set<String>? = null
    private var lastLabels: Set<String>? = null
    private var after: Map<OutcomeContract.Knob, Int>? = null

    /** a new task: the phone's values before anything is done (Blolabel 2: compare with these) */
    @Synchronized fun start(values: Map<OutcomeContract.Knob, Int>) { before = values; sigs.clear(); firstLabels = null; lastLabels = null; after = null }

    /** every screen the task looked at (signature + labels) */
    @Synchronized fun see(sig: Int, labels: Collection<String>) {
        if (sigs.lastOrNull() != sig) sigs.add(sig)
        if (sigs.size > 64) sigs.removeAt(1)   // keep the first (the «before» screen)
        val l = labels.asSequence().map { OutcomeText.n(it).trim() }.filter { it.isNotBlank() }.take(200).toSet()
        if (firstLabels == null) firstLabels = l
        lastLabels = l
    }

    /** the values read at the claim (Blolabel 1: the value itself) */
    @Synchronized fun measured(values: Map<OutcomeContract.Knob, Int>?) { after = values }

    @Synchronized fun view(ev: GoalGate.Evidence): OutcomeContract.View = OutcomeContract.View(ev, before, after, sigs.toList(), firstLabels, lastLabels)

    companion object {
        /**
         * The brightness SLIDER position in % for a raw SCREEN_BRIGHTNESS (Android's BrightnessUtils.convertLinearToGamma: HLG curve;
         * the slider the user sees is gamma, the stored value is linear). [min]/[max] the device's backlight range (1–255 by default).
         */
        fun brightnessPercent(raw: Int, min: Int = 1, max: Int = 255): Int {
            if (max <= min) return 0
            val norm = ((raw - min).toDouble() / (max - min)).coerceIn(0.0, 1.0) * 12.0
            val r = 0.5; val a = 0.17883277; val b = 0.28466892; val c = 0.55991073
            val g = if (norm <= 1.0) kotlin.math.sqrt(norm) * r else a * kotlin.math.ln(norm - b) + c
            return Math.round(g.coerceIn(0.0, 1.0) * 100).toInt()
        }

        fun percent(v: Int, max: Int): Int = if (max <= 0) 0 else Math.round(v * 100.0 / max).toInt().coerceIn(0, 100)
    }
}

// ───────────────────────────────── loop guard (I-02 / H-03): the same no-effect action again ⇒ stop and ask

class LoopGuard {
    enum class Kind { SAME, BLIND }
    private data class Act(val key: String, val sigBefore: Int, var sigAfter: Int? = null)
    private val acts = ArrayList<Act>()
    var loops = 0
        private set

    /** the screen now: the actions waiting for their effect get it */
    @Synchronized fun observe(sig: Int) { acts.filter { it.sigAfter == null }.forEach { it.sigAfter = sig } }

    private fun noEffect(a: Act) = a.sigAfter != null && a.sigAfter == a.sigBefore

    /**
     * Before an action with [key] on the screen [sig]: SAME = this very action already ran [SAME_MAX] times on this same screen with no
     * effect (R:26T165459Z tapped (150,250) twice in a row); BLIND = the last [BLIND_MAX] actions changed nothing on this screen.
     * null = go ahead (the action is recorded).
     */
    @Synchronized fun check(key: String?, sig: Int): Kind? {
        if (key == null) return null
        val same = acts.count { it.key == key && it.sigBefore == sig && noEffect(it) }
        val tail = acts.takeLast(BLIND_MAX)
        val kind = when {
            same >= SAME_MAX -> Kind.SAME
            tail.size == BLIND_MAX && tail.all { noEffect(it) && it.sigBefore == sig } -> Kind.BLIND
            else -> null
        }
        if (kind != null) { loops++; return kind }
        acts.add(Act(key, sig)); if (acts.size > 40) acts.removeAt(0)
        return null
    }

    companion object {
        const val SAME_MAX = 2
        const val BLIND_MAX = 4
        private fun b(v: Int) = (v / 20) * 20

        /** the action's identity: tap_xy coordinates in 2 % buckets, a tap by element, a swipe/scroll by path; null = not watched */
        fun key(tool: String, args: Map<String, Any?>, target: String): String? = when (tool) {
            "tap_xy" -> "xy:${b((args["x"] as? Number)?.toInt() ?: -1)},${b((args["y"] as? Number)?.toInt() ?: -1)}:${(args["count"] as? Number)?.toInt() ?: 1}"
            "tap", "long_press" -> "$tool:$target"
            "swipe" -> "swipe:${listOf("x1", "y1", "x2", "y2").joinToString(",") { b((args[it] as? Number)?.toInt() ?: -1).toString() }}:${args["from_index"] ?: ""}>${args["to_index"] ?: ""}"
            "scroll" -> "scroll:${args["direction"] ?: ""}:${args["index"] ?: ""}"
            else -> null
        }

        /** first loop: the model is told to stop and ask one question */
        fun text(kind: Kind): String = "LOOP: اجرا نشد. " + (if (kind == Kind.SAME) "همین اقدام روی همین صفحه ${FaDigits.toFa(SAME_MAX)} بار انجام شد و صفحه عوض نشد"
            else "${FaDigits.toFa(BLIND_MAX)} اقدام آخر هیچ اثری روی صفحه نداشت") +
            ". حدس نزن و دوباره نزن: اگر نمی‌دانی کجا را بزنی یا منظور کاربر روشن نیست، با ask_user یک سؤال کوتاه با پیش‌فرض خودت بپرس؛ وگرنه راه دیگری برو (read_page، اسکرول، دکمه‌ی دیگر)."

        /** second loop in the task: Velora stops and asks the owner itself */
        const val STOP_TEXT = "گیر کردم؛ چند بار همون‌جا رو زدم و چیزی عوض نشد. بگو دقیقاً چی رو بزنم، یا ولش کنم؟"
        const val STOP_SPEECH = "گیر کَردَم؛ چَند بار هَمون‌جا رو زَدَم و چیزی عَوَض نَشُد. بِگو دَقیقاً چی رو بِزَنَم، یا وِلِش کُنَم؟"
    }
}

// ───────────────────────────────── the planner critic (§144 plans): one opposing-view call before the plan runs

object PlanCritic {
    enum class V { OK, FIX, ASK }
    data class Verdict(val v: V, val why: String = "", val fix: String = "", val q: String = "")

    const val TIMEOUT_MS = 6000L
    const val PLAN_CHARS = 1600

    fun prompt(request: String, plan: String): String =
        "تو منتقدِ مخالفِ یک برنامه‌ی اجرایی روی گوشی هستی. کارت فقط پیدا کردن اشکال واقعی است، نه تعریف.\n" +
            "درخواست کاربر: «${request.take(300)}»\n" +
            "برنامه‌ای که دستیار می‌خواهد اجرا کند:\n${plan.take(PLAN_CHARS)}\n\n" +
            "اشکال واقعی یعنی: (۱) برداشت غلط از درخواست — چیزی که کاربر صریح گفته و برنامه خلافش است (طول، سبک، کلیپ یا فایل، آهنگ، متن روی ویدیو، پلتفرم، نسبت تصویر)؛ " +
            "(۲) ریسک واقعی — پاک کردن یا بازنویسی فایل اصلی، فرستادن یا انتشار بی‌اجازه، کاری که کاربر نخواسته. سلیقه، جزئیات کوچک و پیش‌فرض‌های معقول اشکال نیستند.\n" +
            "فقط یک خط JSON بده، بی توضیح دیگر:\n" +
            "{\"v\":\"ok\"} اگر اشکال واقعی نیست؛\n" +
            "{\"v\":\"fix\",\"why\":\"اشکال در چند کلمه\",\"fix\":\"اصلاح کوتاه برنامه\"} اگر خودت می‌توانی درستش کنی؛\n" +
            "{\"v\":\"ask\",\"why\":\"اشکال در چند کلمه\",\"q\":\"یک سؤال کوتاه فارسی از کاربر با پیش‌فرض\"} فقط اگر بی پرسیدن نمی‌شود فهمید کاربر چه می‌خواهد."

    private fun field(s: String, k: String): String =
        Regex("\"$k\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(s)?.groupValues?.get(1)?.replace("\\\"", "\"")?.replace("\\n", " ")?.trim().orEmpty()

    /** lenient: code fences, prose around the JSON, unknown verdicts ⇒ OK (the critic never blocks a plan by being broken) */
    fun parse(answer: String?): Verdict {
        val a = answer?.trim().orEmpty()
        val json = Regex("\\{[^{}]*\\}").find(a)?.value ?: return Verdict(V.OK, "unparsed")
        val why = field(json, "why").take(160); val fix = field(json, "fix").take(240); val q = field(json, "q").take(200)
        return when (field(json, "v").lowercase()) {
            "ask" -> if (q.isNotBlank()) Verdict(V.ASK, why, fix, q) else if (fix.isNotBlank()) Verdict(V.FIX, why, fix) else Verdict(V.OK, "ask without q")
            "fix" -> if (fix.isNotBlank()) Verdict(V.FIX, why, fix) else Verdict(V.OK, "fix without fix")
            else -> Verdict(V.OK, why)
        }
    }

    /** the plan answer the model sees after the critic */
    fun apply(planOut: String, v: Verdict): String = when (v.v) {
        V.OK -> planOut
        V.FIX -> "$planOut\nمنتقد برنامه (§148): ${v.why.ifBlank { "اشکال" }}. اصلاح: ${v.fix}. برنامه را با همین اصلاح اجرا کن و در جمله‌ی SAY همین را بگو."
        V.ASK -> "ASK: ${v.q}\n(منتقد برنامه §148: ${v.why.ifBlank { "برداشت از درخواست مطمئن نیست" }}. قبل از هر کاری فقط همین یک سؤال را با ask_user بپرس؛ " +
            "بعد edit_plan را دوباره بزن و جواب کاربر را به request اضافه کن. منتقد دوباره نمی‌پرسد.)\n$planOut"
    }

    fun log(v: Verdict): String = "critic (§148): ${v.v}${if (v.why.isNotBlank()) " — ${v.why.take(60)}" else ""}"
}
