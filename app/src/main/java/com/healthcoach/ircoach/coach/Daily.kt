package com.healthcoach.ircoach.coach

/** Wording for the two daily diet messages. Pure functions so they are easy to test. */
object Daily {
    const val HAVE_ALL = "I have everything"
    const val MISSING = "Missing some items"

    private fun slotEmoji(slot: String) = when (slot.lowercase()) {
        "breakfast" -> "🌅"; "lunch" -> "🍛"; "snack" -> "🍎"; "dinner" -> "🌙"; else -> "🍽️"
    }

    /** "Good morning, First Last!" with today's menu. */
    fun morning(name: String, plan: DietPlan, dayIndex: Int): String? {
        val day = plan.day(dayIndex) ?: return null
        val who = name.trim().ifEmpty { null }
        return buildString {
            append("Good morning").append(if (who != null) ", $who" else "").append("! ☀️\nHere's what to eat today (*${day.label}*):")
            day.meals.sortedBy { it.time }.forEach { m ->
                append("\n${slotEmoji(m.slot)} ${m.time} ${m.slot}: ${m.items.joinToString(", ")} (~${m.kcal} kcal)")
            }
            append("\n\nAbout ${day.meals.sumOf { it.kcal }} kcal and ${day.meals.sumOf { it.proteinG }} g protein. Sip water through the day. You've got this! 💪")
        }
    }

    /** Evening: tomorrow's menu plus the ingredients to have ready. */
    fun evening(name: String, plan: DietPlan, tomorrowIndex: Int): String? {
        val day = plan.day(tomorrowIndex) ?: return null
        val first = name.trim().split(" ").firstOrNull()?.takeIf { it.isNotEmpty() }
        val list = plan.shoppingList(tomorrowIndex)
        return buildString {
            append("Hi").append(if (first != null) " $first" else "").append("! 🌙 Quick check for tomorrow (*${day.label}*):")
            day.meals.sortedBy { it.time }.forEach { m -> append("\n- ${m.slot}: ${m.items.joinToString(", ")}") }
            append("\n\n🛒 *Do you have these ready?*\n").append(list.joinToString(", "))
            append("\n\nIf something's missing, get it tonight or I'll suggest a swap.")
        }
    }

    const val HAVE_ALL_REPLY = "Perfect, you're all set for tomorrow! 🌟 Sleep well."
    const val ASK_WHAT_MISSING = "No worries. Tell me what's missing (e.g. *no paneer, no spinach*) and I'll suggest swaps you can make with what you have."
    const val NO_AI_MISSING =
        "Noted. Add those to your shopping list for tomorrow morning, or swap with something similar from your kitchen (another dal for dal, any green leafy veg for spinach)."
}
