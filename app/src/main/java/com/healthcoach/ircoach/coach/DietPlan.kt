package com.healthcoach.ircoach.coach

import org.json.JSONArray
import org.json.JSONObject

data class PlannedMeal(
    val slot: String, val time: String, val items: List<String>, val kcal: Int, val proteinG: Int,
    val ingredients: List<String> = emptyList(),
)
data class PlanDay(val label: String, val meals: List<PlannedMeal>)
data class DietPlan(
    val summary: String,
    val kcal: Int,
    val proteinG: Int,
    val days: List<PlanDay>,
    val limit: List<String>,
    val tips: List<String>,
    val doctorNote: String,
) {
    /** Meal for [slot] on the day-template that rotates with [dayIndex]. */
    fun meal(slot: String, dayIndex: Int): PlannedMeal? =
        day(dayIndex)?.meals?.firstOrNull { it.slot.equals(slot, true) }

    /** The day-template used on a given day number (rotates through the templates). */
    fun day(dayIndex: Int): PlanDay? = days.getOrNull(if (days.isEmpty()) 0 else Math.floorMod(dayIndex, days.size))

    /** Distinct ingredients needed for that day, falling back to the dish names for plans made before ingredients existed. */
    fun shoppingList(dayIndex: Int): List<String> =
        day(dayIndex)?.meals.orEmpty().flatMap { m -> m.ingredients.ifEmpty { m.items } }
            .map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }

    /** "HH:mm" for the first meal of [slot] in the first day template, used to set reminder times. */
    fun timeFor(slot: String): String? = days.firstOrNull()?.meals?.firstOrNull { it.slot.equals(slot, true) }?.time

    fun render(): String = buildString {
        append("*Your diet chart* (~${kcal} kcal, ~${proteinG} g protein a day)\n").append(summary)
        days.forEach { d ->
            append("\n\n*${d.label}*")
            d.meals.forEach { m -> append("\n- ${m.time} ${m.slot}: ${m.items.joinToString(", ")} (~${m.kcal} kcal)") }
        }
        if (limit.isNotEmpty()) append("\n\n*Go easy on:* ").append(limit.joinToString(", "))
        if (tips.isNotEmpty()) append("\n\n*Tips:*").also { tips.forEach { t -> append("\n- $t") } }
        if (doctorNote.isNotBlank()) append("\n\n").append(doctorNote)
        append("\n\n_Rotate the day plans. This is lifestyle guidance, not medical treatment._")
    }

    fun toJson(): String = JSONObject()
        .put("summary", summary).put("daily_kcal", kcal).put("protein_g", proteinG)
        .put("limit", JSONArray(limit)).put("tips", JSONArray(tips)).put("doctor_note", doctorNote)
        .put("days", JSONArray(days.map { d ->
            JSONObject().put("label", d.label).put("meals", JSONArray(d.meals.map { m ->
                JSONObject().put("slot", m.slot).put("time", m.time).put("items", JSONArray(m.items))
                    .put("ingredients", JSONArray(m.ingredients)).put("kcal", m.kcal).put("protein_g", m.proteinG)
            }))
        })).toString()

    companion object {
        fun parse(json: String): DietPlan {
            val o = JSONObject(json)
            fun strs(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.getString(it) }
            val days = o.getJSONArray("days").let { arr ->
                (0 until arr.length()).map { i ->
                    val d = arr.getJSONObject(i)
                    PlanDay(d.getString("label"), d.getJSONArray("meals").let { ma ->
                        (0 until ma.length()).map { j ->
                            val m = ma.getJSONObject(j)
                            PlannedMeal(m.getString("slot"), m.optString("time", ""), strs(m.getJSONArray("items")), m.optInt("kcal"), m.optInt("protein_g"), strs(m.optJSONArray("ingredients")))
                        }
                    })
                }
            }
            return DietPlan(
                o.optString("summary"), o.getInt("daily_kcal").coerceAtLeast(Nutrition.MIN_KCAL), o.optInt("protein_g"),
                days, strs(o.optJSONArray("limit")), strs(o.optJSONArray("tips")), o.optString("doctor_note"),
            )
        }
    }
}

/** Checks a generated plan against what the person told us, so a "veg" plan never contains chicken. */
object DietCheck {
    private val MEAT = listOf(
        "chicken", "mutton", "lamb", "beef", "pork", "fish", "prawn", "shrimp", "crab", "meat", "keema", "salmon", "tuna",
        "bacon", "ham", "sausage", "seafood", "turkey", "duck", "liver", "squid", "mackerel", "sardine", "anchov",
    )
    private val EGG = listOf("egg", "omelette", "omelet")

    /** [pref] is "veg", "nonveg" or "mixed". Returns human-readable problems; empty means the plan is fine. */
    fun violations(pref: String, dislikes: String, plan: DietPlan): List<String> {
        val dislikeWords = dislikes.lowercase().split(Regex("[,;/\\n]|\\band\\b|\\bor\\b")).map { it.trim() }
            .filter { it.length >= 3 && it !in setOf("nothing", "none", "no", "nothing in particular") }
        val out = mutableListOf<String>()
        plan.days.forEach { d ->
            d.meals.forEach { m ->
                (m.items + m.ingredients).forEach { item ->
                    val t = item.lowercase()
                    if (pref == "veg" && (MEAT.any { Regex("\\b$it").containsMatchIn(t) } || EGG.any { Regex("\\b$it").containsMatchIn(t) }))
                        out += "\"$item\" is not vegetarian"
                    dislikeWords.firstOrNull { w -> t.contains(w) }?.let { out += "\"$item\" contains \"$it\" which they dislike or can't eat" }
                }
            }
        }
        return out.distinct()
    }
}
