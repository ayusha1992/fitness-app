package com.gluvanta.app.coach

/** The guided health intake that runs in chat for a new person. */
object Intake {
    const val STATE = "intake_step"          // current step, or "" when not in intake
    const val DONE = "intake_done"
    const val KEY_NAME = "intake_name"
    const val KEY_COMPLAINTS = "intake_complaints"
    const val KEY_BACKGROUND = "intake_background"
    const val KEY_DIET = "intake_diet"       // veg | nonveg | mixed
    const val KEY_LIKES = "intake_likes"
    const val KEY_DISLIKES = "intake_dislikes"

    const val S_NAME = "name"
    const val S_COMPLAINTS = "complaints"
    const val S_BACKGROUND = "background"
    const val S_REPORTS = "reports"
    const val S_DIET = "diet"
    const val S_LIKES = "likes"
    const val S_DISLIKES = "dislikes"

    val DIET_OPTIONS = listOf("Vegetarian", "Non-vegetarian", "Mixed (both)")
    const val REPORT_DONE = "Done uploading"
    const val REPORT_NONE = "No reports"
    const val NOTHING = "Nothing in particular"

    val WELCOME =
        "Hi, I'm Gluvanta, your health coach. 👋 I'll ask a few questions first, like a doctor's intake, so your plan fits *you*.\n\n" +
            "I'm an AI coach, not a doctor. I can read your reports and build a diet chart, but I can't diagnose or change medicines.\n\n" +
            "First, *what's your first and last name?*"

    fun askComplaints(name: String) =
        "Nice to meet you, ${name.trim().split(" ").first()}! 😊\n\n" +
            "*What's troubling you, or what do you want help with?* (symptoms, weight, sugar, PCOD, energy, digestion…)"

    const val ASK_BACKGROUND =
        "Thanks for telling me. A few quick details, all in one message:\n" +
            "- age and sex, height and weight\n" +
            "- health conditions (diabetes, thyroid, BP, PCOD…) and how long\n" +
            "- medicines you take\n" +
            "- pregnant or breastfeeding?\n" +
            "- any food allergies"

    const val ASK_REPORTS =
        "Do you have recent test reports (blood sugar, HbA1c, lipids, thyroid, CBC/haemoglobin, vitamin D/B12)? 📄\n" +
            "Tap the *report button* 📎 next to the camera to upload a PDF or photo. You can send several. I'll read them against WHO standards. " +
            "Tap *Done uploading* when finished, or *No reports*."

    const val ASK_DIET = "Are you *vegetarian, non-vegetarian or mixed*? (Mixed means you eat both.)"
    const val ASK_LIKES = "What do you *love eating*? Tell me dishes, cuisines, fruits, snacks, even cravings. The more the better."
    const val ASK_DISLIKES = "And what do you *dislike or can't eat*? (foods you hate, allergies, fasting days, religious rules, textures)"
    const val BUILDING = "Thanks, that's everything I need. Building your diet chart now… 🥗"

    /** Symptoms that need a clinician before any diet advice. Matched on the complaint text. */
    private val RED_FLAGS = Regex(
        "chest (pain|tightness)|breathless\\w*|shortness of breath|faint\\w*|passed out|blood in (stool|urine|vomit)|vomiting blood|" +
            "black stool|severe (headache|abdominal pain)|numbness|slurred speech|confus\\w*|seizure|palpitation\\w*|can't breathe",
        RegexOption.IGNORE_CASE,
    )
    fun hasRedFlag(text: String) = RED_FLAGS.containsMatchIn(text)

    const val RED_FLAG_REPLY =
        "⚠️ What you describe can be serious. Please see a doctor or go to urgent care *today* before changing your diet. " +
            "In India call 112 for an emergency. I'll still build a gentle plan, but please get checked first."

    fun dietKey(answer: String): String? {
        val t = answer.lowercase()
        return when {
            t.contains("non") || t.contains("meat") || t.contains("chicken") || t.contains("fish") -> "nonveg"
            t.contains("mixed") || t.contains("both") || t.contains("egg") -> "mixed"
            t.contains("veg") -> "veg"
            else -> null
        }
    }

    fun dietLabel(key: String) = when (key) {
        "veg" -> "Vegetarian (no meat, fish or eggs)"
        "nonveg" -> "Non-vegetarian"
        else -> "Mixed (eats vegetarian and non-vegetarian)"
    }
}
