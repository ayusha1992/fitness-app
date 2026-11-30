package com.healthcoach.ircoach.coach

import android.content.Context
import com.healthcoach.ircoach.BuildConfig
import com.healthcoach.ircoach.data.Db
import com.healthcoach.ircoach.data.FoodItem
import com.healthcoach.ircoach.data.Nutrients
import com.healthcoach.ircoach.data.Settings
import org.json.JSONException
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * The coaching flow. Weigh-ins and the weight-gain checklist run offline ([WeightCheck]);
 * meal photos and free-form questions go to Gemini.
 * All methods block (database + network); call them from Dispatchers.IO.
 */
class CoachEngine(private val ctx: Context) {
    private val db = Db.get(ctx)
    private val settings = Settings(ctx)
    private val today = TodayRepo(ctx)
    private val lock = Any()

    private val programDocs: String by lazy {
        ctx.assets.open("program_guidelines.md").bufferedReader().use { it.readText() }
    }

    private val whoDocs: String by lazy {
        ctx.assets.open("who_reference.md").bufferedReader().use { it.readText() }
    }

    // ---------- inbound ----------
    fun onText(text: String) = synchronized(lock) {
        db.addMessage("user", text)
        // Safety first: crisis / disordered-eating language never goes to the model or the weight parser.
        if (Mind.isCrisis(text)) { db.addMessage("assistant", Mind.CRISIS_REPLY); return@synchronized }
        if (Mind.isDisorderedEating(text)) { db.addMessage("assistant", Mind.DISORDERED_REPLY); return@synchronized }
        val mode = db.getState(KEY_MODE, MODE_IDLE)
        if (db.getState(Intake.STATE).isNotEmpty() && handleIntake(text)) return@synchronized
        if (DIET_REQUEST.containsMatchIn(text) && db.dietPlanJson() != null) {
            db.addMessage("assistant", DietPlan.parse(db.dietPlanJson()!!).render()); return@synchronized
        }
        if (handlePantry(text)) return@synchronized
        if (mode == MODE_MOOD && handleMood(text)) return@synchronized
        WaterParser.parse(text)?.let { logWater(it); return@synchronized }
        if (mode == MODE_WEIGHT_FOLLOWUP && handleFollowup(text)) return@synchronized
        val kg = WeightParser.parse(text, expecting = mode == MODE_AWAITING_WEIGHT)
        if (kg != null) {
            handleWeight(kg)
            return@synchronized
        }
        if (settings.apiKey.isBlank() && BuildConfig.RELAY_URL.isBlank()) {
            db.addMessage("assistant", Prompts.OFFLINE_HELP)
            return@synchronized
        }
        val event = if (mode == MODE_AWAITING_WEIGHT)
            "You asked for today's weight and they haven't sent a number yet; gently remind them after replying." else null
        db.addMessage("assistant", chat(event))
    }

    /** [jpeg] must already be downscaled; [imagePath] is the saved copy shown in the chat. */
    fun onPhoto(jpeg: ByteArray, imagePath: String, caption: String) = synchronized(lock) {
        if (db.getState(Intake.STATE) == Intake.S_REPORTS) { onReport(listOf(jpeg), listOf(imagePath), caption); return@synchronized }
        val b64 = android.util.Base64.encodeToString(jpeg, android.util.Base64.NO_WRAP)
        val prompt = Prompts.FOOD_INSTRUCTIONS + (if (caption.isNotBlank()) "\n\nTheir caption: \"$caption\"" else "")
        val turn = Gemini.Turn("user", listOf(Gemini.Part.Text(contextBlock(null) + "\n\n" + prompt), Gemini.Part.Image(b64)))
        val a = try {
            JSONObject(gemini().call(systemPrompt(), listOf(turn), Prompts.FOOD_SCHEMA))
        } catch (e: Exception) {
            db.addMessage("user", caption.ifBlank { "📷" }, "[sent a food photo] $caption", imagePath)
            if (e is CoachException) throw e
            throw CoachException("Couldn't read the photo analysis. Please try again.", e)
        }

        try {
            if (!a.getBoolean("is_food")) {
                db.addMessage("user", caption.ifBlank { "📷" }, "[sent a photo that isn't food] $caption", imagePath)
                db.addMessage("assistant", a.getString("message"))
                return@synchronized
            }
            val itemsArr = a.getJSONArray("items")
            val items = (0 until itemsArr.length()).map {
                val o = itemsArr.getJSONObject(it)
                FoodItem(o.getString("name"), o.getString("portion"), o.getInt("calories"))
            }
            val today = LocalDate.now()
            val mealType = a.getString("meal_type")
            val kcal = a.optInt("total_calories", items.sumOf { it.calories })
            val nutrients = Nutrients(
                a.optDouble("protein_g", 0.0), a.optDouble("carbs_g", 0.0), a.optDouble("fat_g", 0.0), a.optDouble("fibre_g", 0.0),
            )
            db.addMeal(today, mealType, items, kcal, a.getString("health_rating"), a.toString(), nutrients)

            val st = this.today.state()
            val e = st.eaten
            val tally = "\n\n📊 Today so far: ~${st.eatenKcal} of ${st.targets.kcal} kcal · protein ${e.proteinG.toInt()}/${st.targets.proteinG} g · " +
                "fibre ${e.fibreG.toInt()}/${st.targets.fibreG} g\n" + Nutrition.remainingText(st.remaining) + "\n" + st.next.text
            val summary = items.joinToString { "${it.name} (${it.portion}, ~${it.calories} kcal)" }
            db.addMessage(
                "user", caption.ifBlank { "📷" },
                "[sent a photo of their $mealType: $summary; total ~$kcal kcal; rated ${a.getString("health_rating")}] $caption".trim(),
                imagePath,
            )
            db.addMessage("assistant", a.getString("message") + tally)
        } catch (e: JSONException) {
            db.addMessage("user", caption.ifBlank { "📷" }, "[sent a food photo] $caption", imagePath)
            throw CoachException("Couldn't read the photo analysis. Please try again.", e)
        }
    }

    /** Quick-reply buttons to show under the chat, if a checklist question is pending. */
    fun pendingOptions(): List<String> = synchronized(lock) {
        when (db.getState(Intake.STATE)) {
            Intake.S_REPORTS -> return listOf(Intake.REPORT_DONE, Intake.REPORT_NONE)
            Intake.S_DIET -> return Intake.DIET_OPTIONS
            Intake.S_DISLIKES -> return listOf(Intake.NOTHING)
            S_BUILDING -> return listOf("Retry")
        }
        if (db.getState(KEY_MODE, MODE_IDLE) == MODE_MOOD) return Mind.MOOD_LABELS + "Skip"
        if (db.getState(KEY_PANTRY) == PANTRY_ASK + LocalDate.now()) return listOf(Daily.HAVE_ALL, Daily.MISSING)
        if (db.getState(KEY_MODE, MODE_IDLE) != MODE_WEIGHT_FOLLOWUP) return emptyList()
        val idx = db.getState(KEY_Q, "0").toIntOrNull() ?: 0
        val q = WeightCheck.QUESTIONS.getOrNull(idx) ?: return emptyList()
        q.options + "Skip"
    }

    // ---------- reminders (called from the alarm receiver) ----------
    /** Returns the reminder text if one should be shown, or null if not needed. */
    fun weightReminder(): String? = synchronized(lock) {
        if (db.weightOn(LocalDate.now()) != null) return null
        db.setState(KEY_MODE, MODE_AWAITING_WEIGHT)
        db.addMessage("assistant", Prompts.WEIGHT_REMINDER)
        Prompts.WEIGHT_REMINDER
    }

    fun mealReminder(meal: String): String? = synchronized(lock) {
        if (db.mealsOn(LocalDate.now()).any { it.mealType == meal }) return null
        val planned = db.dietPlanJson()?.let { runCatching { DietPlan.parse(it) }.getOrNull() }?.meal(meal, dayNumber(LocalDate.now()))
        val body = if (planned != null)
            "Time for *$meal* 🍽️ Your plan: ${planned.items.joinToString(", ")} (~${planned.kcal} kcal). Snap a photo when you eat and I'll log it."
        else Prompts.mealReminder(meal)
        db.addMessage("assistant", body)
        body
    }

    // ---------- health intake, reports, diet chart ----------
    /** Starts the guided intake for a brand-new person (empty chat, never done). Returns true if it started. */
    fun startIntakeIfNew(): Boolean = synchronized(lock) {
        if (db.allMessages().isNotEmpty() || db.getState(Intake.DONE).isNotEmpty() || db.getState(Intake.STATE).isNotEmpty()) return false
        startIntake(); true
    }

    fun startIntake() = synchronized(lock) {
        listOf(Intake.KEY_NAME, Intake.KEY_COMPLAINTS, Intake.KEY_BACKGROUND, Intake.KEY_DIET, Intake.KEY_LIKES, Intake.KEY_DISLIKES, Intake.DONE)
            .forEach { db.setState(it, "") }
        db.setState(Intake.STATE, Intake.S_NAME)
        db.addMessage("assistant", Intake.WELCOME)
    }

    /** Consumes [text] as an intake answer. Returns true if handled. */
    private fun handleIntake(text: String): Boolean {
        val t = text.trim()
        when (db.getState(Intake.STATE)) {
            Intake.S_NAME -> {
                val name = t.replace(Regex("\\s+"), " ").take(60)
                if (name.length < 2 || name.any { it.isDigit() }) {
                    db.addMessage("assistant", "Please type your first and last name, e.g. *Asha Verma*."); return true
                }
                db.setState(Intake.KEY_NAME, name)
                settings.userName = name
                db.setState(Intake.STATE, Intake.S_COMPLAINTS)
                db.addMessage("assistant", Intake.askComplaints(name))
            }
            Intake.S_COMPLAINTS -> {
                db.setState(Intake.KEY_COMPLAINTS, t)
                if (Intake.hasRedFlag(t)) db.addMessage("assistant", Intake.RED_FLAG_REPLY)
                db.setState(Intake.STATE, Intake.S_BACKGROUND)
                db.addMessage("assistant", Intake.ASK_BACKGROUND)
            }
            Intake.S_BACKGROUND -> {
                db.setState(Intake.KEY_BACKGROUND, t)
                if (Intake.hasRedFlag(t)) db.addMessage("assistant", Intake.RED_FLAG_REPLY)
                db.setState(Intake.STATE, Intake.S_REPORTS)
                db.addMessage("assistant", Intake.ASK_REPORTS)
            }
            Intake.S_REPORTS -> {
                val done = t.equals(Intake.REPORT_DONE, true) || t.equals(Intake.REPORT_NONE, true) ||
                    t.lowercase().let { it == "done" || it == "no" || it == "skip" || it.startsWith("no report") }
                if (!done) {
                    db.addMessage("assistant", "Tap the 📎 button to upload a report, or tap *Done uploading* / *No reports* to continue.")
                    return true
                }
                db.setState(Intake.STATE, Intake.S_DIET)
                db.addMessage("assistant", Intake.ASK_DIET)
            }
            Intake.S_DIET -> {
                val key = Intake.dietKey(t)
                if (key == null) { db.addMessage("assistant", "Please tap *Vegetarian*, *Non-vegetarian* or *Mixed*."); return true }
                db.setState(Intake.KEY_DIET, key)
                db.setState(Intake.STATE, Intake.S_LIKES)
                db.addMessage("assistant", Intake.ASK_LIKES)
            }
            Intake.S_LIKES -> {
                db.setState(Intake.KEY_LIKES, t)
                db.setState(Intake.STATE, Intake.S_DISLIKES)
                db.addMessage("assistant", Intake.ASK_DISLIKES)
            }
            Intake.S_DISLIKES -> {
                db.setState(Intake.KEY_DISLIKES, if (t.equals(Intake.NOTHING, true)) "" else t)
                db.addMessage("assistant", Intake.BUILDING)
                buildPlan()
            }
            S_BUILDING -> buildPlan()
            else -> return false
        }
        return true
    }

    /** Reads uploaded report pages (photos or PDF pages) and checks them against the WHO reference. */
    fun onReport(jpegs: List<ByteArray>, imagePaths: List<String>, caption: String = "") = synchronized(lock) {
        val label = caption.ifBlank { "📄 Test report" }
        val parts = mutableListOf<Gemini.Part>(Gemini.Part.Text(contextBlock(null) + "\n\n" + Prompts.REPORT_INSTRUCTIONS))
        jpegs.forEach { parts += Gemini.Part.Image(android.util.Base64.encodeToString(it, android.util.Base64.NO_WRAP)) }
        val a = try {
            JSONObject(gemini().call(systemPrompt(), listOf(Gemini.Turn("user", parts)), Prompts.REPORT_SCHEMA))
        } catch (e: Exception) {
            db.addMessage("user", label, "[uploaded a test report]", imagePaths.firstOrNull())
            if (e is CoachException) throw e
            throw CoachException("Couldn't read that report. Please try a clearer photo or PDF.", e)
        }
        db.addMessage("user", label, "[uploaded a test report: ${a.optString("report_type")}]", imagePaths.firstOrNull())
        if (!a.optBoolean("is_report")) { db.addMessage("assistant", a.getString("message")); return@synchronized }
        db.addReport(a.optString("report_type", "Report"), a.optString("summary"), a.toString())
        var msg = a.getString("message")
        when (a.optString("see_doctor")) {
            "urgent" -> msg += "\n\n🚨 *Please see a doctor today.*"
            "soon" -> msg += "\n\n⚠️ Please book a doctor visit soon to review this."
        }
        msg += "\n\n_This is not a diagnosis. Your doctor makes the final call._"
        if (db.getState(Intake.STATE) == Intake.S_REPORTS) msg += "\nSend another page, or tap *Done uploading*."
        db.addMessage("assistant", msg)
    }

    private fun intakeSummary(): String = buildString {
        val complaints = db.getState(Intake.KEY_COMPLAINTS)
        if (complaints.isBlank()) return ""
        append("<intake>\nMain concerns: ").append(complaints)
        append("\nBackground (age, conditions, medicines, allergies): ").append(db.getState(Intake.KEY_BACKGROUND))
        db.getState(Intake.KEY_DIET).takeIf { it.isNotBlank() }?.let { append("\nDiet type: ").append(Intake.dietLabel(it)) }
        append("\nLikes: ").append(db.getState(Intake.KEY_LIKES))
        append("\nDislikes / cannot eat: ").append(db.getState(Intake.KEY_DISLIKES).ifBlank { "none stated" })
        val reports = db.recentReports(5)
        if (reports.isNotEmpty()) append("\nTest reports: ").append(reports.joinToString("; ") { "${it.first} ${it.second}: ${it.third}" })
        append("\n</intake>")
    }

    private fun buildPlan() {
        val pref = db.getState(Intake.KEY_DIET, "mixed")
        val dislikes = db.getState(Intake.KEY_DISLIKES)
        if (settings.apiKey.isBlank() && BuildConfig.RELAY_URL.isBlank()) {
            db.setState(Intake.STATE, ""); db.setState(Intake.DONE, "1")
            db.addMessage("assistant", "I've saved your answers, but building a diet chart needs the AI service, which isn't available in this build.")
            return
        }
        var note = ""
        var plan: DietPlan? = null
        var problems = emptyList<String>()
        try {
            for (attempt in 0..1) {
                val prompt = Prompts.dietInstructions(Nutrition.MIN_KCAL) + "\n\n" + intakeSummary() + note
                val json = gemini().call(systemPrompt(), listOf(Gemini.Turn("user", listOf(Gemini.Part.Text(prompt)))), Prompts.DIET_SCHEMA)
                val p = DietPlan.parse(json)
                problems = DietCheck.violations(pref, dislikes, p)
                plan = p
                if (problems.isEmpty()) break
                note = "\n\nYour previous attempt broke the rules: ${problems.joinToString("; ")}. Fix every one and keep everything else."
            }
        } catch (e: Exception) {
            db.setState(Intake.STATE, S_BUILDING)
            db.addMessage("assistant", "I couldn't build the chart just now (${(e as? CoachException)?.message ?: "a network or format problem"}). Tap *Retry* in a moment.")
            return
        }
        val p = plan!!
        db.saveDietPlan(p.toJson())
        settings.calorieTarget = p.kcal
        if (p.proteinG > 0) settings.proteinTarget = p.proteinG
        p.timeFor("breakfast")?.takeIf { runCatching { java.time.LocalTime.parse(it) }.isSuccess }?.let { settings.breakfastTime = it }
        p.timeFor("lunch")?.takeIf { runCatching { java.time.LocalTime.parse(it) }.isSuccess }?.let { settings.lunchTime = it }
        p.timeFor("dinner")?.takeIf { runCatching { java.time.LocalTime.parse(it) }.isSuccess }?.let { settings.dinnerTime = it }
        com.healthcoach.ircoach.reminders.Reminders.scheduleAll(ctx)
        db.setState(Intake.STATE, ""); db.setState(Intake.DONE, "1")
        var msg = p.render()
        if (problems.isNotEmpty()) msg += "\n\n⚠️ Please double-check these before eating: ${problems.joinToString("; ")}."
        db.addMessage("assistant", msg)
        db.addMessage(
            "assistant",
            "I've set your daily goals (~${p.kcal} kcal, ${p.proteinG} g protein) and your meal reminders to match the chart. 🔔 " +
                "I'll remind you at each meal time with what's planned. Say *diet chart* any time to see it again.",
        )
    }

    // ---------- daily diet messages ----------
    private fun plan(): DietPlan? = db.dietPlanJson()?.let { runCatching { DietPlan.parse(it) }.getOrNull() }

    /** Rotation index for a date; the same number on every call that day so morning and evening agree. */
    private fun dayNumber(d: LocalDate) = d.toEpochDay().toInt()

    /** 07:30 style message: greets by full name and lists today's meals. Null if no diet chart yet. */
    fun morningGreeting(): String? = synchronized(lock) {
        val text = Daily.morning(settings.userName, plan() ?: return null, dayNumber(LocalDate.now())) ?: return null
        db.addMessage("assistant", text)
        text
    }

    /** 20:00 message: tomorrow's menu and a "do you have these ingredients?" prompt with quick replies. */
    fun eveningCheck(): String? = synchronized(lock) {
        val tomorrow = LocalDate.now().plusDays(1)
        val text = Daily.evening(settings.userName, plan() ?: return null, dayNumber(tomorrow)) ?: return null
        db.addMessage("assistant", text)
        db.setState(KEY_PANTRY, PANTRY_ASK + LocalDate.now())
        text
    }

    /** Handles the answer to the evening ingredient check. Returns true if consumed. */
    private fun handlePantry(text: String): Boolean {
        val state = db.getState(KEY_PANTRY)
        val today = LocalDate.now().toString()
        when {
            state == PANTRY_ASK + today && text.equals(Daily.HAVE_ALL, true) -> {
                db.setState(KEY_PANTRY, ""); db.addMessage("assistant", Daily.HAVE_ALL_REPLY); return true
            }
            state == PANTRY_ASK + today && text.equals(Daily.MISSING, true) -> {
                db.setState(KEY_PANTRY, PANTRY_LIST + today); db.addMessage("assistant", Daily.ASK_WHAT_MISSING); return true
            }
            state == PANTRY_LIST + today -> {
                db.setState(KEY_PANTRY, "")
                if (settings.apiKey.isBlank() && BuildConfig.RELAY_URL.isBlank()) {
                    db.addMessage("assistant", Daily.NO_AI_MISSING); return true
                }
                val tomorrow = LocalDate.now().plusDays(1)
                val meals = plan()?.day(dayNumber(tomorrow))?.meals.orEmpty()
                    .joinToString("; ") { "${it.slot}: ${it.items.joinToString(", ")} (needs ${it.ingredients.joinToString(", ")})" }
                db.addMessage(
                    "assistant",
                    chat(
                        "They are missing these ingredients for tomorrow's plan: \"$text\". Tomorrow's plan: $meals. " +
                            "Suggest simple swaps using common kitchen items, keeping their diet type, dislikes and calories similar.",
                    ),
                )
                return true
            }
        }
        return false
    }

    // ---------- water, mood (offline) ----------
    fun logWater(ml: Int) = synchronized(lock) {
        val d = LocalDate.now()
        db.addWater(d, ml)
        db.addMessage("assistant", "+$ml ml logged. " + today.state().hydrationNote)
    }

    /** Quick-add from the Today screen / notification. No chat message is written. */
    fun addWaterSilently(ml: Int) = synchronized(lock) { db.addWater(LocalDate.now(), ml) }

    fun undoWater() = synchronized(lock) { db.undoWater(LocalDate.now()) }

    fun logMood(score: Int, note: String = "") = synchronized(lock) {
        db.addMood(score, note)
        db.setState(KEY_MODE, MODE_IDLE)
        val avg = db.recentMoods(7).map { it.score }.average()
        db.addMessage("assistant", Mind.moodReply(score, avg, LocalDate.now().dayOfYear))
    }

    private fun handleMood(text: String): Boolean {
        val t = text.trim()
        if (t.equals("skip", true)) { db.setState(KEY_MODE, MODE_IDLE); db.addMessage("assistant", "No problem. I'm here whenever you want to talk. 💛"); return true }
        val idx = Mind.MOOD_LABELS.indexOfFirst { it.equals(t, true) }
        if (idx < 0) return false // free text: fall through to normal chat
        logMood(idx + 1)
        return true
    }

    fun moodCheckin(): String? = synchronized(lock) {
        if (db.recentMoods(1).lastOrNull()?.ts?.startsWith(LocalDate.now().toString()) == true) return null
        db.setState(KEY_MODE, MODE_MOOD)
        db.addMessage("assistant", Prompts.MOOD_CHECKIN)
        Prompts.MOOD_CHECKIN
    }

    /** Hydration nudge text if the user is behind pace and hasn't drunk in the last 90 min; null otherwise. */
    fun hydrationNudge(): String? = synchronized(lock) {
        val now = java.time.LocalDateTime.now()
        val st = today.state(now)
        val pace = Nutrition.hydrationPace(st.targets.waterMl, now.toLocalTime())
        if (st.waterMl >= pace || st.waterMl >= st.targets.waterMl) return null
        val last = db.lastWaterTime(now.toLocalDate())?.let { java.time.LocalTime.parse(it) }
        if (last != null && last.plusMinutes(90).isAfter(now.toLocalTime())) return null
        st.hydrationNote.also { db.addMessage("assistant", it) }
    }

    /** Evening motivation covering what's left to hit today's goals. */
    fun motivationNudge(): String? = synchronized(lock) {
        val st = today.state()
        val gap = Mind.gapNudge(st.progress)
        (st.motivation + if (gap.isNotEmpty()) "\n$gap" else "").also { db.addMessage("assistant", it) }
    }

    /** Heads-up before the next planned meal: what's left and what to eat. Null if nothing useful to say. */
    fun nextMealNudge(): String? = synchronized(lock) {
        val st = today.state()
        if (st.next.slot == "none") return null
        (Nutrition.remainingText(st.remaining) + "\n" + st.next.text).also { db.addMessage("assistant", it) }
    }

    /** A weight read from a connected smart scale/watch. Used only if today's weigh-in is still missing. */
    fun onDeviceWeight(kg: Double) = synchronized(lock) {
        if (kg !in 25.0..300.0 || db.weightOn(LocalDate.now()) != null) return@synchronized
        db.addMessage("assistant", "⚖️ I picked up ${"%.1f".format(kg)} kg from your connected device, so no need to type it.")
        handleWeight(kg)
    }

    // ---------- weight (offline) ----------
    private fun handleWeight(kg: Double) {
        val today = LocalDate.now()
        val prev = db.previousWeight(today)
        val already = db.weightOn(today)
        db.upsertWeight(today, kg)
        val start = db.recentWeights(100_000).firstOrNull()?.second
        val yday = db.mealsOn(today.minusDays(1))
        val r = WeightCheck.weighIn(
            kg = kg,
            prevKg = prev?.second,
            gapDays = prev?.let { ChronoUnit.DAYS.between(it.first, today) } ?: 0,
            startKg = start,
            yesterdayOnPlan = if (yday.isEmpty()) null else yday.none { it.healthRating == "unhealthy" },
            corrected = already != null,
            dayIndex = today.dayOfYear,
        )
        db.addMessage("assistant", r.message)
        if (r.trend == WeightCheck.Trend.INCREASED) {
            db.setState(KEY_MODE, MODE_WEIGHT_FOLLOWUP)
            db.setState(KEY_Q, "0")
            db.setState(KEY_ANSWERS, "{}")
            db.setState(KEY_DELTA, r.delta.toString())
            db.addMessage("assistant", WeightCheck.questionText(0))
        } else {
            db.setState(KEY_MODE, MODE_IDLE)
        }
    }

    /** Returns true if [text] was consumed as a checklist answer (or a re-prompt was sent). */
    private fun handleFollowup(text: String): Boolean {
        val idx = db.getState(KEY_Q, "0").toIntOrNull() ?: 0
        val q = WeightCheck.QUESTIONS.getOrNull(idx) ?: run { finishFollowup(); return true }
        val answers = runCatching { JSONObject(db.getState(KEY_ANSWERS, "{}")) }.getOrDefault(JSONObject())
        if (text.trim().equals("skip", ignoreCase = true)) {
            finishFollowup(answers)
            return true
        }
        val ans = WeightCheck.matchAnswer(q, text)
        if (ans == null) {
            if (WeightParser.parse(text, expecting = false) != null) return false // a new weight; handle normally
            db.addMessage("assistant", "Tap one of the options below 👇 (or tap *Skip* to stop the questions).")
            return true
        }
        answers.put(q.id, ans)
        db.setState(KEY_ANSWERS, answers.toString())
        if (idx + 1 < WeightCheck.QUESTIONS.size) {
            db.setState(KEY_Q, (idx + 1).toString())
            db.addMessage("assistant", WeightCheck.questionText(idx + 1))
        } else {
            finishFollowup(answers)
        }
        return true
    }

    private fun finishFollowup(answers: JSONObject = JSONObject()) {
        val map = answers.keys().asSequence().associateWith { answers.getString(it) }
        val delta = db.getState(KEY_DELTA, "0").toDoubleOrNull() ?: 0.0
        db.addMessage("assistant", WeightCheck.conclusion(map, delta))
        db.setState(KEY_MODE, MODE_IDLE)
    }

    // ---------- Gemini ----------
    private fun chat(event: String?): String {
        val history = db.recentMessages(30).dropWhile { it.role != "user" }
        val turns = mutableListOf<Gemini.Turn>()
        history.forEachIndexed { i, m ->
            val text = if (i == history.lastIndex) contextBlock(event) + "\n\n" + m.modelText else m.modelText
            val last = turns.lastOrNull()
            // Merge consecutive same-role messages (e.g. a reminder followed by a reply) into one turn.
            if (last != null && last.role == m.role) turns[turns.lastIndex] = last.copy(parts = last.parts + Gemini.Part.Text(text))
            else turns += Gemini.Turn(m.role, listOf(Gemini.Part.Text(text)))
        }
        if (turns.isEmpty() || turns.last().role != "user") {
            turns += Gemini.Turn("user", listOf(Gemini.Part.Text(contextBlock(event))))
        }
        return gemini().call(systemPrompt(), turns).trim()
    }

    private fun gemini(): Gemini {
        return Gemini(settings.apiKey, settings.model, BuildConfig.RELAY_URL, settings.deviceId)
    }

    private fun systemPrompt(): String = buildString {
        append(Prompts.PERSONA)
        append("\n\n# Program knowledge\n<document name=\"program_guidelines\">\n").append(programDocs).append("\n</document>")
        if (settings.courseNotes.isNotBlank()) {
            append("\n<document name=\"my_course_material\">\n").append(settings.courseNotes)
            append("\n</document>\n(The course material overrides the general guidelines.)")
        }
        append("\n\n# About the person\n").append(settings.profile)
        append("\n\n# Reference standards (WHO first)\n<document name=\"who_reference\">\n").append(whoDocs).append("\n</document>")
        intakeSummary().takeIf { it.isNotEmpty() }?.let { append("\n\n").append(it) }
    }

    private fun contextBlock(event: String?): String = buildString {
        val now = LocalDateTime.now()
        append("<context>\nCurrent local time: ").append(now.format(DateTimeFormatter.ofPattern("EEEE dd MMM yyyy, HH:mm", Locale.US)))
        val weights = db.recentWeights(14)
        append("\n").append(
            if (weights.isEmpty()) "No weights logged yet."
            else "Recent weights (kg): " + weights.joinToString { "${it.first}: ${it.second}" }
        )
        val st = today.state(now)
        val meals = st.meals
        if (meals.isEmpty()) append("\nNo meals logged today yet.")
        else {
            append("\nMeals logged today:")
            meals.forEach { m -> append("\n- ${m.time} ${m.mealType}: ${m.items.joinToString { it.name }} (~${m.calories} kcal, ${m.healthRating})") }
            append("\nTotal today: ~${meals.sumOf { it.calories }} kcal")
        }
        val t = st.targets
        append("\nTargets today: ${t.kcal} kcal, protein ${t.proteinG} g, fibre ${t.fibreG} g, water ${t.waterMl} ml.")
        append("\nEaten: protein ${st.eaten.proteinG.toInt()} g, carbs ${st.eaten.carbsG.toInt()} g, fat ${st.eaten.fatG.toInt()} g, fibre ${st.eaten.fibreG.toInt()} g. Water: ${st.waterMl} ml.")
        append("\n").append(Nutrition.remainingText(st.remaining))
        if (st.next.slot != "none") append("\nSuggested next meal: ").append(st.next.text.replace("\n", " "))
        st.activity?.let { append("\nFrom their fitness device: ${it.steps} steps, ${it.activeKcal} active kcal, ${it.workoutMinutes} min exercise, sleep ${it.sleepMinutes / 60}h${it.sleepMinutes % 60}m.") }
        db.recentMoods(5).takeIf { it.isNotEmpty() }?.let { append("\nRecent mood check-ins (1 low - 5 great): " + it.joinToString { m -> "${m.ts.take(10)}: ${m.score}" }) }
        val yday = db.mealsOn(now.toLocalDate().minusDays(1))
        if (yday.isNotEmpty()) {
            append("\nYesterday's meals: ")
            append(yday.joinToString("; ") { m -> "${m.time} ${m.mealType}: ${m.items.joinToString { it.name }}" })
        }
        if (event != null) append("\nEVENT: ").append(event)
        append("\n</context>")
    }

    companion object {
        const val KEY_MODE = "mode"
        private const val KEY_Q = "followup_q"
        private const val KEY_ANSWERS = "followup_answers"
        private const val KEY_DELTA = "followup_delta"
        const val MODE_IDLE = "idle"
        const val MODE_AWAITING_WEIGHT = "awaiting_weight"
        const val MODE_WEIGHT_FOLLOWUP = "weight_followup"
        const val MODE_MOOD = "mood"
        private const val S_BUILDING = "building"
        private const val KEY_PANTRY = "pantry"
        private const val PANTRY_ASK = "ask:"
        private const val PANTRY_LIST = "list:"
        private val DIET_REQUEST = Regex("\\b(show|see|view|send|what'?s|my)\\b.*\\b(diet|meal)\\s*(chart|plan)\\b|^diet\\s*(chart|plan)$", RegexOption.IGNORE_CASE)
    }
}
