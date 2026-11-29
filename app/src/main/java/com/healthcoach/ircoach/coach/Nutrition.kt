package com.healthcoach.ircoach.coach

import com.healthcoach.ircoach.data.Activity
import com.healthcoach.ircoach.data.Meal
import com.healthcoach.ircoach.data.Nutrients
import java.time.LocalTime
import kotlin.math.max
import kotlin.math.roundToInt

/** Daily goals. Grams for nutrients, ml for water. */
data class Targets(val kcal: Int, val proteinG: Int, val carbsG: Int, val fatG: Int, val fibreG: Int, val waterMl: Int)

/** What is left of today's goals. Negative values are clamped to 0; [over] flags calories exceeded. */
data class Remaining(val kcal: Int, val proteinG: Int, val carbsG: Int, val fatG: Int, val fibreG: Int, val waterMl: Int, val over: Boolean)

data class MealIdea(val name: String, val kcal: Int, val proteinG: Int, val fibreG: Int)

data class NextMeal(val slot: String, val time: LocalTime?, val kcalBudget: Int, val idea: MealIdea?, val text: String)

/** Pure, offline nutrition maths. No Android dependencies so it is unit-testable. */
object Nutrition {
    /** Hard floor from the coach safety rules: never suggest eating under this. */
    const val MIN_KCAL = 1200

    fun defaultTargets(weightKg: Double?, kcalOverride: Int?, proteinOverride: Int? = null, waterOverride: Int? = null): Targets {
        val kcal = (kcalOverride ?: 1500).coerceAtLeast(MIN_KCAL)
        val protein = proteinOverride ?: weightKg?.let { (it * 1.2).roundToInt() }?.coerceIn(50, 140) ?: 60
        val fat = (kcal * 0.25 / 9).roundToInt()
        val carbs = ((kcal - protein * 4 - fat * 9) / 4.0).roundToInt().coerceAtLeast(0)
        val water = waterOverride ?: weightKg?.let { (it * 35).roundToInt().coerceIn(1800, 4000) } ?: 2500
        return Targets(kcal, protein, carbs, fat, 30, water)
    }

    /**
     * Today's targets, nudged by device data: half of burned active calories is added back (capped at 400)
     * so a workout day isn't under-fuelled, and a workout adds 500 ml of water.
     */
    fun adjustForActivity(t: Targets, a: Activity?): Targets {
        if (a == null) return t
        val bonus = (a.activeKcal / 2).coerceIn(0, 400)
        val water = if (a.workoutMinutes >= 20) 500 else 0
        val protein = if (a.workoutMinutes >= 20) 10 else 0
        return t.copy(kcal = t.kcal + bonus, proteinG = t.proteinG + protein, waterMl = t.waterMl + water)
    }

    fun eaten(meals: List<Meal>): Pair<Int, Nutrients> =
        meals.sumOf { it.calories } to meals.fold(Nutrients()) { acc, m -> acc + m.nutrients }

    fun remaining(t: Targets, meals: List<Meal>, waterMl: Int): Remaining {
        val (kcal, n) = eaten(meals)
        fun left(target: Int, used: Double) = max(0, (target - used).roundToInt())
        return Remaining(
            kcal = max(0, t.kcal - kcal),
            proteinG = left(t.proteinG, n.proteinG),
            carbsG = left(t.carbsG, n.carbsG),
            fatG = left(t.fatG, n.fatG),
            fibreG = left(t.fibreG, n.fibreG),
            waterMl = max(0, t.waterMl - waterMl),
            over = kcal > t.kcal,
        )
    }

    /** Small WFPB / Indian-friendly catalogue used for offline suggestions. */
    val IDEAS = listOf(
        MealIdea("Moong dal chilla (2) with mint chutney", 260, 16, 6),
        MealIdea("Sprouts chaat with cucumber and lemon", 180, 12, 8),
        MealIdea("Tofu bhurji with 1 jowar roti", 320, 22, 7),
        MealIdea("Rajma (1 katori) with salad and ½ cup brown rice", 380, 17, 12),
        MealIdea("Chana masala (1 katori) with cucumber raita-free salad", 340, 16, 11),
        MealIdea("Mixed dal (1 katori), sautéed greens and 1 roti", 360, 18, 10),
        MealIdea("Vegetable and lentil soup with a handful of roasted chana", 250, 15, 9),
        MealIdea("Quinoa-veg pulao with a bowl of sambar", 400, 15, 9),
        MealIdea("Roasted chana and a small apple", 170, 8, 7),
        MealIdea("Edamame or boiled chickpeas with lemon and pepper", 150, 12, 6),
        MealIdea("Besan-veg cheela (2) with greens", 280, 14, 6),
        MealIdea("Palak tofu with 1 bajra roti", 340, 20, 8),
    )

    private val SLOT_ORDER = listOf("breakfast", "lunch", "snack", "dinner")

    /**
     * Next meal advice. [slotTimes] maps breakfast/lunch/dinner to "HH:mm". A snack slot sits mid-afternoon.
     * Spacing: at least 3 h after the last logged meal, and never after the dinner time (IR-friendly early dinner).
     */
    fun nextMeal(
        now: LocalTime,
        meals: List<Meal>,
        remaining: Remaining,
        slotTimes: Map<String, LocalTime>,
    ): NextMeal {
        val logged = meals.map { it.mealType }.toSet()
        val dinnerAt = slotTimes["dinner"] ?: LocalTime.of(20, 0)
        val snackAt = (slotTimes["lunch"] ?: LocalTime.of(13, 30)).plusHours(3)

        if (remaining.over || remaining.kcal < 100) {
            return NextMeal(
                "none", null, 0, null,
                if (remaining.over) "You've reached today's calorie goal. Skip more food tonight; water or herbal tea is perfect. 🍵"
                else "Only ~${remaining.kcal} kcal left, so you're basically done for today. Water or herbal tea if you want something. 🍵",
            )
        }

        val pending = SLOT_ORDER.filter { it !in logged }
        // A slot whose time has long passed without a log is treated as skipped, except dinner.
        val candidates = pending.filter { slot ->
            val at = slotAt(slot, slotTimes, snackAt)
            slot == "dinner" || slot == "snack" || at.plusHours(2).isAfter(now)
        }
        val slot = candidates.firstOrNull() ?: return NextMeal(
            "none", null, 0, null, "No more meals planned today. If you're hungry, have something light with protein.",
        )

        val lastMeal = meals.maxOfOrNull { LocalTime.parse(it.time) }
        var at = slotAt(slot, slotTimes, snackAt)
        if (at.isBefore(now)) at = now.plusMinutes(15)
        if (lastMeal != null && lastMeal.plusHours(3).isAfter(at)) at = lastMeal.plusHours(3)
        at = roundTo5(at)
        val late = slot == "dinner" && at.isAfter(dinnerAt.plusMinutes(30))

        val slotsLeft = candidates.size
        val budget = (remaining.kcal / slotsLeft).coerceIn(100, 600).let { if (slot == "snack") it.coerceAtMost(220) else it }
        val needProtein = remaining.proteinG.toDouble() / slotsLeft
        val idea = pick(budget, needProtein)

        val text = buildString {
            append("Next: *$slot* around *${fmt(at)}*")
            if (late) append(" (try to eat before ${fmt(dinnerAt)} so it settles before sleep)")
            append(". Aim for ~$budget kcal")
            if (needProtein >= 10) append(" and ~${needProtein.roundToInt()} g protein")
            append(".")
            if (idea != null) append("\nIdea: ${idea.name} (~${idea.kcal} kcal, ${idea.proteinG} g protein).")
        }
        return NextMeal(slot, at, budget, idea, text)
    }

    private fun pick(budget: Int, proteinWanted: Double): MealIdea? =
        IDEAS.filter { it.kcal <= budget }
            .maxByOrNull { it.proteinG.coerceAtMost(max(proteinWanted, 8.0).roundToInt()) * 10 + it.fibreG - (budget - it.kcal) / 20 }
            ?: IDEAS.minByOrNull { it.kcal }

    private fun slotAt(slot: String, times: Map<String, LocalTime>, snackAt: LocalTime): LocalTime = when (slot) {
        "snack" -> snackAt
        else -> times[slot] ?: when (slot) {
            "breakfast" -> LocalTime.of(9, 0)
            "lunch" -> LocalTime.of(13, 30)
            else -> LocalTime.of(20, 0)
        }
    }

    private fun roundTo5(t: LocalTime): LocalTime {
        val m = ((t.minute + 2) / 5) * 5
        return t.withMinute(0).withSecond(0).withNano(0).plusMinutes(m.toLong())
    }

    fun fmt(t: LocalTime) = "%02d:%02d".format(t.hour, t.minute)

    /** One-line remaining summary for chat/notifications. */
    fun remainingText(r: Remaining): String =
        if (r.over) "Calories: goal reached. Protein left ${r.proteinG} g, fibre ${r.fibreG} g."
        else "Left today: ${r.kcal} kcal, protein ${r.proteinG} g, carbs ${r.carbsG} g, fat ${r.fatG} g, fibre ${r.fibreG} g."

    // ---- hydration ----
    /** Expected intake by [now] if drinking evenly between 07:00 and 21:00. */
    fun hydrationPace(targetMl: Int, now: LocalTime): Int {
        val start = LocalTime.of(7, 0)
        val end = LocalTime.of(21, 0)
        if (!now.isAfter(start)) return 0
        if (!now.isBefore(end)) return targetMl
        val frac = (now.toSecondOfDay() - start.toSecondOfDay()).toDouble() / (end.toSecondOfDay() - start.toSecondOfDay())
        return (targetMl * frac / 50).roundToInt() * 50
    }

    fun hydrationMessage(drunkMl: Int, targetMl: Int, now: LocalTime): String {
        val pace = hydrationPace(targetMl, now)
        val left = max(0, targetMl - drunkMl)
        return when {
            left == 0 -> "💧 Water goal done ($drunkMl ml). Brilliant."
            drunkMl >= pace -> "💧 On track: $drunkMl of $targetMl ml. ${left} ml to go."
            else -> "💧 Behind by ~${pace - drunkMl} ml. Have a glass (250 ml) now; $left ml left for today."
        }
    }
}
