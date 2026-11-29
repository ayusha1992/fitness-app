package com.healthcoach.ircoach.coach

import android.content.Context
import com.healthcoach.ircoach.data.Activity
import com.healthcoach.ircoach.data.Db
import com.healthcoach.ircoach.data.Meal
import com.healthcoach.ircoach.data.Nutrients
import com.healthcoach.ircoach.data.Settings
import java.time.LocalDate
import java.time.LocalTime

/** Everything the Today screen, reminders and the AI context need, computed from the database. */
data class TodayState(
    val day: LocalDate,
    val targets: Targets,
    val meals: List<Meal>,
    val eatenKcal: Int,
    val eaten: Nutrients,
    val remaining: Remaining,
    val waterMl: Int,
    val hydrationNote: String,
    val next: NextMeal,
    val activity: Activity?,
    val progress: Progress,
    val motivation: String,
    val lastMood: Int?,
)

class TodayRepo(ctx: Context) {
    private val db = Db.get(ctx)
    private val settings = Settings(ctx)

    fun slotTimes(): Map<String, LocalTime> = settings.mealReminders().associate { (k, v) ->
        k to (runCatching { LocalTime.parse(v) }.getOrNull() ?: LocalTime.of(12, 0))
    }

    fun targetsFor(day: LocalDate): Targets {
        val base = Nutrition.defaultTargets(
            db.recentWeights(1).lastOrNull()?.second, settings.calorieTarget, settings.proteinTarget, settings.waterTarget,
        )
        return Nutrition.adjustForActivity(base, db.activityOn(day))
    }

    fun state(now: java.time.LocalDateTime = java.time.LocalDateTime.now()): TodayState {
        val day = now.toLocalDate()
        val targets = targetsFor(day)
        val meals = db.mealsOn(day)
        val water = db.waterOn(day)
        val rem = Nutrition.remaining(targets, meals, water)
        val (kcal, nutr) = Nutrition.eaten(meals)
        val act = db.activityOn(day)
        val moods = db.recentMoods(7)
        val weights = db.recentWeights(100_000)
        val progress = Progress(
            kcalLeft = rem.kcal,
            proteinLeft = rem.proteinG,
            waterPct = if (targets.waterMl > 0) (water * 100 / targets.waterMl) else 0,
            steps = act?.steps,
            mealsLogged = meals.size,
            loggingStreakDays = loggingStreak(day),
            weightDeltaKg = if (weights.size >= 2) weights.last().second - weights.first().second else null,
            avgMood = moods.takeIf { it.isNotEmpty() }?.map { it.score }?.average(),
        )
        return TodayState(
            day, targets, meals, kcal, nutr, rem, water,
            Nutrition.hydrationMessage(water, targets.waterMl, now.toLocalTime()),
            Nutrition.nextMeal(now.toLocalTime(), meals, rem, slotTimes()),
            act, progress, Mind.motivation(progress, day.dayOfYear),
            moods.lastOrNull()?.takeIf { it.ts.startsWith(day.toString()) }?.score,
        )
    }

    /** Consecutive days (ending today or yesterday) with at least one meal logged. */
    private fun loggingStreak(today: LocalDate): Int {
        var d = if (db.mealsOn(today).isNotEmpty()) today else today.minusDays(1)
        var n = 0
        while (n < 365 && db.mealsOn(d).isNotEmpty()) { n++; d = d.minusDays(1) }
        return n
    }
}
