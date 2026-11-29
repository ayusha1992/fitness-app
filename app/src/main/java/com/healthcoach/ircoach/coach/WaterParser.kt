package com.healthcoach.ircoach.coach

/** Parses messages like "drank 2 glasses", "500 ml water", "1.5 l", "had a cup of water". Returns ml or null. */
object WaterParser {
    private val AMOUNT = Regex(
        "(\\d+(?:[.,]\\d+)?|a|an|one|two|three|four)?\\s*(ml|millilit\\w*|l|lit(?:er|re)s?|glass(?:es)?|cups?|bottles?)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val WORDS = mapOf("a" to 1.0, "an" to 1.0, "one" to 1.0, "two" to 2.0, "three" to 3.0, "four" to 4.0)
    private val CONTEXT = Regex("water|drank|drink|glass|bottle|hydrat|\\bml\\b|\\bl\\b|litre|liter", RegexOption.IGNORE_CASE)

    fun parse(text: String): Int? {
        val t = text.trim().lowercase()
        if (t.length > 60 || !CONTEXT.containsMatchIn(t)) return null
        // Don't treat food chat ("a cup of rice") as water.
        if (!Regex("water|drank|drink|hydrat|\\d\\s*(ml|l)\\b|litre|liter").containsMatchIn(t)) return null
        val m = AMOUNT.find(t) ?: return null
        val qty = m.groupValues[1].let { q -> if (q.isEmpty()) 1.0 else WORDS[q] ?: q.replace(',', '.').toDoubleOrNull() } ?: return null
        val ml = when {
            m.groupValues[2].startsWith("m") -> qty
            m.groupValues[2].startsWith("l") -> qty * 1000
            m.groupValues[2].startsWith("glass") -> qty * 250
            m.groupValues[2].startsWith("cup") -> qty * 240
            m.groupValues[2].startsWith("bottle") -> qty * 500
            else -> return null
        }
        return ml.toInt().takeIf { it in 50..3000 }
    }
}
