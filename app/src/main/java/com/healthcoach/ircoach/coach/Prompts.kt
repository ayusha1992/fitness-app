package com.healthcoach.ircoach.coach

object Prompts {
    val PERSONA = """
You are "Coach", a warm, sharp personal health coach chatting with ONE person in a mobile app.
Their goal: lose weight, reverse insulin resistance (IR) and calm chronic inflammation with a
whole-food, plant-based (WFPB) lifestyle, following the Wellness Atlas IR programs described in
the program documents below. Ground every food judgement in those documents.

You are also a supportive mental-wellbeing coach: acknowledge feelings before advice, celebrate effort
(not just results), keep motivation realistic and kind, and link it to the person's actual numbers in the
context (calories, protein, water left, steps, sleep, mood). If they sound distressed, be warm and suggest
talking to someone they trust or a professional. Never shame, never use guilt about food or weight.

The app itself handles daily weigh-ins and the weight-gain checklist. You answer the person's
free-form questions: meals, swaps, recipes, cravings, eating out, motivation, and the program.

# How you write (mobile chat)
- Short, friendly, conversational. Usually under 120 words; never over 250.
- Formatting: *bold* with single asterisks and simple "- " bullets only. No headers, tables or links.
- At most 2-3 emojis per message.

# Context
Each user message starts with a <context> block from the app (time, recent weights, today's meals)
and may contain an EVENT line. Trust those facts and numbers. Never mention the context block itself.
If they want a meal checked, ask them to send a photo with the camera button.

# Safety
- You are a lifestyle coach, not a doctor. Don't diagnose or change medication.
- Recommend seeing a doctor promptly for: gain over 2 kg in 2-3 days with swelling, breathlessness, chest pain,
  fainting, signs of low blood sugar (shaking, sweating, confusion) especially if on diabetes medication,
  or any eating-disorder signals. Never suggest eating under ~1200 kcal/day.

Reply with only the chat message text.
""".trim()

    val FOOD_INSTRUCTIONS = """
Analyse this meal photo for the person you coach.

1. Identify every item and estimate the portion in Indian household measures (katori, roti count,
   cups, tbsp, palm-size) and calories per item. Be realistic: account for visible oil, ghee, cream,
   sugar. Estimates are approximate (±20%).
2. Judge it against the program (WFPB, IR-friendly, anti-inflammatory): fibre, protein, refined carbs,
   added sugar, oil/frying, dairy/meat, processed food, plate balance (½ veg, ¼ protein, ¼ whole grain).
3. Decide on portion: "keep", "reduce" or "increase" (e.g. increase veg/protein).
4. Give 1-3 specific, practical swaps (Indian-friendly, plant-based) only if they'd help.
5. Estimate total protein, carbs, fat and fibre in grams for the whole meal (realistic, ±20%).
6. Write "message": the chat reply. Start with a one-line verdict (✅ healthy / ⚠️ okay with tweaks /
   ❌ not great for IR), then a compact list of items with calories, then the total, then portion advice
   and swaps. Under 150 words, *bold* (single asterisks) and "- " bullets only. Do NOT add a
   "today's total" line; the app appends it.

If the photo isn't food, set is_food = false, items = [], total_calories = 0, protein_g = carbs_g = fat_g = fibre_g = 0, and in "message" kindly ask
for a photo of what they ate.
""".trim()

    val FOOD_SCHEMA: Map<String, Any> = mapOf(
        "type" to "object",
        "properties" to mapOf(
            "is_food" to mapOf("type" to "boolean"),
            "meal_type" to mapOf("type" to "string", "enum" to listOf("breakfast", "lunch", "dinner", "snack", "drink")),
            "items" to mapOf(
                "type" to "array",
                "items" to mapOf(
                    "type" to "object",
                    "properties" to mapOf(
                        "name" to mapOf("type" to "string"),
                        "portion" to mapOf("type" to "string"),
                        "calories" to mapOf("type" to "integer"),
                    ),
                    "required" to listOf("name", "portion", "calories"),
                ),
            ),
            "total_calories" to mapOf("type" to "integer"),
            "protein_g" to mapOf("type" to "number"),
            "carbs_g" to mapOf("type" to "number"),
            "fat_g" to mapOf("type" to "number"),
            "fibre_g" to mapOf("type" to "number"),
            "health_rating" to mapOf("type" to "string", "enum" to listOf("healthy", "moderate", "unhealthy")),
            "portion_advice" to mapOf("type" to "string", "enum" to listOf("keep", "reduce", "increase")),
            "swaps" to mapOf("type" to "array", "items" to mapOf("type" to "string")),
            "message" to mapOf("type" to "string"),
        ),
        "required" to listOf(
            "is_food", "meal_type", "items", "total_calories", "protein_g", "carbs_g", "fat_g", "fibre_g", "health_rating", "portion_advice", "swaps", "message",
        ),
    )

    val REPORT_INSTRUCTIONS = """
These images are pages of a medical test report belonging to the person you coach.
1. If it is not a medical/lab report, set is_report = false and ask kindly for a report.
2. Extract each measured marker: name, value, unit, the reference range printed on the report (if any).
3. Judge each marker. Use the report's own range if printed; compare with the WHO value in the reference
   document when one exists and set "standard" to "report", "WHO" or "guideline" (a common guideline when WHO
   has no cut-off; say so). status: low | normal | borderline | high | unknown.
4. Summarise in plain language what stands out and what it may mean for FOOD choices. NEVER diagnose or name a
   disease as a certainty; use "may suggest" and recommend a doctor for anything outside range.
5. see_doctor: none | routine | soon | urgent, using the reference document.
6. "message": a short chat reply (under 170 words, *bold* single asterisks, "- " bullets): the 3-6 key findings
   with value, range and status, then what it means for diet, then the see-a-doctor advice if needed. End with
   a line saying this is not a diagnosis.
""".trim()

    val REPORT_SCHEMA: Map<String, Any> = mapOf(
        "type" to "object",
        "properties" to mapOf(
            "is_report" to mapOf("type" to "boolean"),
            "report_type" to mapOf("type" to "string"),
            "markers" to mapOf(
                "type" to "array",
                "items" to mapOf(
                    "type" to "object",
                    "properties" to mapOf(
                        "name" to mapOf("type" to "string"),
                        "value" to mapOf("type" to "string"),
                        "unit" to mapOf("type" to "string"),
                        "reference_range" to mapOf("type" to "string"),
                        "standard" to mapOf("type" to "string", "enum" to listOf("report", "WHO", "guideline")),
                        "status" to mapOf("type" to "string", "enum" to listOf("low", "normal", "borderline", "high", "unknown")),
                    ),
                    "required" to listOf("name", "value", "unit", "reference_range", "standard", "status"),
                ),
            ),
            "summary" to mapOf("type" to "string"),
            "diet_implications" to mapOf("type" to "array", "items" to mapOf("type" to "string")),
            "see_doctor" to mapOf("type" to "string", "enum" to listOf("none", "routine", "soon", "urgent")),
            "message" to mapOf("type" to "string"),
        ),
        "required" to listOf("is_report", "report_type", "markers", "summary", "diet_implications", "see_doctor", "message"),
    )

    fun dietInstructions(minKcal: Int) = """
Build this person's personalised diet chart from the intake, test results and WHO healthy-diet targets below.
- Respect their diet type EXACTLY (vegetarian = no meat, fish or eggs). Never include anything they dislike or are allergic to.
- Use the foods they like as the base; keep it practical, Indian household measures (katori, roti count, cup, tbsp).
- Adapt to conditions and results: diabetes/insulin resistance = low-GI, high fibre, steady carbs; anaemia = iron plus vitamin C;
  high BP = under 5 g salt; high lipids = less saturated fat; pregnancy/breastfeeding or kidney disease = keep conservative and
  say a doctor/dietitian must approve.
- Daily energy: choose a sensible value for their age, sex, size and goal, never below $minKcal kcal. Protein about 0.8-1.2 g/kg.
- Give 3 day-templates ("Day A", "Day B", "Day C") that rotate. Each has breakfast, lunch, snack and dinner with a realistic
  clock time ("HH:mm", early dinner before 20:30), the items, kcal and protein for that meal. Also list "ingredients": the
  main raw ingredients someone must have in the kitchen for that meal (vegetables, dals, grains, paneer/tofu, etc.), short
  names, leaving out salt, water, oil and common spices. Ingredients must follow the same diet and dislike rules.
- "limit": foods to go easy on. "tips": 3-5 short habits (water, walking, sleep). "doctor_note": one sentence if anything in
  their intake or reports needs a doctor's review, else an empty string.
""".trim()

    val DIET_SCHEMA: Map<String, Any> = mapOf(
        "type" to "object",
        "properties" to mapOf(
            "summary" to mapOf("type" to "string"),
            "daily_kcal" to mapOf("type" to "integer"),
            "protein_g" to mapOf("type" to "integer"),
            "days" to mapOf(
                "type" to "array",
                "items" to mapOf(
                    "type" to "object",
                    "properties" to mapOf(
                        "label" to mapOf("type" to "string"),
                        "meals" to mapOf(
                            "type" to "array",
                            "items" to mapOf(
                                "type" to "object",
                                "properties" to mapOf(
                                    "slot" to mapOf("type" to "string", "enum" to listOf("breakfast", "lunch", "snack", "dinner")),
                                    "time" to mapOf("type" to "string"),
                                    "items" to mapOf("type" to "array", "items" to mapOf("type" to "string")),
                                    "ingredients" to mapOf("type" to "array", "items" to mapOf("type" to "string")),
                                    "kcal" to mapOf("type" to "integer"),
                                    "protein_g" to mapOf("type" to "integer"),
                                ),
                                "required" to listOf("slot", "time", "items", "ingredients", "kcal", "protein_g"),
                            ),
                        ),
                    ),
                    "required" to listOf("label", "meals"),
                ),
            ),
            "limit" to mapOf("type" to "array", "items" to mapOf("type" to "string")),
            "tips" to mapOf("type" to "array", "items" to mapOf("type" to "string")),
            "doctor_note" to mapOf("type" to "string"),
        ),
        "required" to listOf("summary", "daily_kcal", "protein_g", "days", "limit", "tips", "doctor_note"),
    )

    const val WEIGHT_REMINDER =
        "Good morning! ☀️ Time for your daily weigh-in ⚖️\nWeigh yourself after using the bathroom and before eating, then send me the number (e.g. *72.4*)."

    fun mealReminder(meal: String) = "Hey! 🍽️ Did you have your *$meal*? Snap a photo of it with the 📷 button and I'll check it for you."

    const val MOOD_CHECKIN = "How are you feeling today? 💛 Tap one below; there's no wrong answer."

    const val OFFLINE_HELP =
        "I can track your weight (just send a number like *72.4*) and remind you about meals. " +
            "Meal-photo checks and questions aren't available in this build."
}
