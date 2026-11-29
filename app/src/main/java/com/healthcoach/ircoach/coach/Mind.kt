package com.healthcoach.ircoach.coach

/** Snapshot of how the day/week is going; input to the offline motivation messages. */
data class Progress(
    val kcalLeft: Int,
    val proteinLeft: Int,
    val waterPct: Int,
    val steps: Long?,
    val mealsLogged: Int,
    val loggingStreakDays: Int,
    val weightDeltaKg: Double?,   // current minus start; negative = lost
    val avgMood: Double?,         // 1..5 over recent check-ins
)

/** Offline mental-wellbeing support: mood check-in replies, motivation, and crisis detection. */
object Mind {
    val MOOD_LABELS = listOf("😞 Low", "😕 Meh", "😐 Okay", "🙂 Good", "😄 Great")

    private val CRISIS = Regex(
        "\\b(suicid\\w*|kill myself|end (my|it all)|want to die|don'?t want to (live|be here)|self[- ]?harm|hurt myself|no reason to live)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val DISORDERED = Regex(
        "\\b(starv\\w*|purge|purging|make myself (throw up|vomit)|binge and|hate my body)\\b",
        RegexOption.IGNORE_CASE,
    )

    fun isCrisis(text: String) = CRISIS.containsMatchIn(text)
    fun isDisorderedEating(text: String) = DISORDERED.containsMatchIn(text)

    /** Shown instead of any AI reply when a crisis phrase is detected. Never routed to the model. */
    val CRISIS_REPLY =
        "I'm really glad you told me, and I'm sorry it feels this heavy. You don't have to carry it alone. 💛\n\n" +
            "Please reach out to someone right now:\n" +
            "- *India:* Tele-MANAS 14416 (free, 24x7), or emergency 112\n" +
            "- *Elsewhere:* your local emergency number, or a crisis line in your country\n" +
            "- Or tell someone near you, even just \"I'm not okay\".\n\n" +
            "I'm a lifestyle coach, not a counsellor, so a trained person is the right support for this. " +
            "I'm here too, and weight, food and targets can wait."

    val DISORDERED_REPLY =
        "Thank you for being honest. Your worth isn't measured by food or weight. 💛 " +
            "What you describe can be a sign of a hard relationship with food, and a doctor or counsellor can help with that. " +
            "Please consider talking to one (Tele-MANAS 14416 in India). Let's pause the targets for today; I'm here to support you either way."

    /** Reply to a 1..5 mood check-in. Kind, short, and nudges toward one small action. */
    fun moodReply(score: Int, recentAvg: Double?, dayIndex: Int): String {
        val low = score <= 2
        val base = when (score) {
            1 -> listOf(
                "That sounds like a tough day, and it's okay to feel it. 💛 Be gentle with yourself; today, showing up is enough.",
                "Thanks for being honest. Low days happen and they pass. Let's keep today very simple.",
            )
            2 -> listOf(
                "A bit flat today, I hear you. Small wins still count.",
                "Meh days are normal. You don't need to be perfect, just steady.",
            )
            3 -> listOf(
                "Steady is good. Steady beats perfect every time.",
                "Okay is a fine place to be. Let's make it a little better with one small thing.",
            )
            4 -> listOf(
                "Love that! Ride the good mood into your next healthy choice. 🙂",
                "Nice, glad you're feeling good. Keep that momentum going.",
            )
            else -> listOf(
                "Fantastic! 🎉 Notice what's working today and repeat it tomorrow.",
                "That's great to hear! Your energy is a real asset. Use it well today.",
            )
        }[dayIndex % 2]
        val action = if (low) smallActions[dayIndex % smallActions.size] else ""
        val trend = if (recentAvg != null && recentAvg < 2.5)
            "\n\nYour mood has been low for a few days. If it keeps going, please talk to someone you trust or a counsellor. It's a strength, not a weakness."
        else ""
        return (base + (if (action.isNotEmpty()) "\n\nTry this: $action" else "") + trend).trim()
    }

    private val smallActions = listOf(
        "a glass of water and 5 slow breaths (in 4, out 6).",
        "a 10-minute walk outside, no phone.",
        "text one person who makes you smile.",
        "write down three things that went okay today, however small.",
        "stretch for 3 minutes and put on a song you like.",
    )

    /** Offline motivation, tuned to the day's numbers. Used for notifications and the Today card. */
    fun motivation(p: Progress, dayIndex: Int): String {
        val lines = mutableListOf<String>()
        if (p.loggingStreakDays >= 3) lines += "🔥 ${p.loggingStreakDays}-day logging streak. Consistency is what moves the needle."
        p.weightDeltaKg?.let {
            if (it <= -0.5) lines += "📉 You're down ${"%.1f".format(-it)} kg since you started. That's real progress."
        }
        if (p.waterPct >= 100) lines += "💧 Water goal smashed today."
        else if (p.waterPct in 60..99) lines += "💧 ${p.waterPct}% of your water goal, nearly there."
        p.steps?.let { if (it >= 8000) lines += "👟 ${it} steps today. Your body is thanking you." }
        if (p.proteinLeft in 1..30) lines += "💪 Just ${p.proteinLeft} g protein to go. One good meal gets you there."
        if (p.avgMood != null && p.avgMood < 2.5) lines += "💛 Be kind to yourself this week. Progress isn't a straight line."

        val generic = listOf(
            "Small choices, repeated, beat perfect plans. What's your next good one?",
            "You don't have to be perfect today, just a little better than yesterday.",
            "Every healthy meal is a vote for the person you're becoming.",
            "Tired or not, the 10-minute version still counts.",
            "Slips are data, not failure. Learn, reset, carry on.",
            "Your future self is cheering for what you do next. 🙌",
        )
        val head = lines.getOrNull(dayIndex % maxOf(lines.size, 1))
        return head ?: generic[dayIndex % generic.size]
    }

    /** Goal-gap nudge: what's still needed to hit today's targets. Empty when nothing to say. */
    fun gapNudge(p: Progress): String {
        val bits = mutableListOf<String>()
        if (p.proteinLeft >= 20) bits += "${p.proteinLeft} g protein"
        if (p.waterPct < 70) bits += "more water"
        return if (bits.isEmpty()) "" else "To hit today's goals: " + bits.joinToString(" and ") + ". You've got this."
    }
}
