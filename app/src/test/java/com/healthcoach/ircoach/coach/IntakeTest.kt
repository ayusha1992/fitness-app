package com.healthcoach.ircoach.coach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IntakeTest {
    private fun plan(vararg items: String) = DietPlan(
        "s", 1500, 70,
        listOf(PlanDay("Day A", listOf(PlannedMeal("lunch", "13:00", items.toList(), 400, 20)))),
        emptyList(), emptyList(), "",
    )

    @Test fun dietKeyUnderstandsAnswers() {
        assertEquals("veg", Intake.dietKey("Vegetarian"))
        assertEquals("nonveg", Intake.dietKey("Non-vegetarian"))
        assertEquals("mixed", Intake.dietKey("Mixed (both)"))
        assertNull(Intake.dietKey("hmm not sure"))
    }

    @Test fun redFlagsDetected() {
        assertTrue(Intake.hasRedFlag("I get chest pain when I climb stairs"))
        assertTrue(Intake.hasRedFlag("sometimes I faint"))
        assertFalse(Intake.hasRedFlag("I want to lose weight and my sugar is high"))
    }

    @Test fun vegPlanRejectsMeatFishAndEgg() {
        assertTrue(DietCheck.violations("veg", "", plan("Dal", "Brinjal curry")).isEmpty())
        assertEquals(1, DietCheck.violations("veg", "", plan("Grilled chicken salad")).size)
        assertEquals(1, DietCheck.violations("veg", "", plan("Egg bhurji")).size)
        assertTrue(DietCheck.violations("mixed", "", plan("Egg bhurji", "Fish curry")).isEmpty())
    }

    @Test fun dislikesAreEnforced() {
        val v = DietCheck.violations("mixed", "mushroom, bitter gourd and brinjal", plan("Mushroom masala", "Dal"))
        assertEquals(1, v.size)
        assertTrue(DietCheck.violations("mixed", "nothing", plan("Dal")).isEmpty())
    }

    @Test fun planRoundTripsAndRotates() {
        val p = DietPlan(
            "Low GI", 1100, 60,
            listOf(
                PlanDay("Day A", listOf(PlannedMeal("breakfast", "08:30", listOf("Oats"), 300, 12))),
                PlanDay("Day B", listOf(PlannedMeal("breakfast", "08:30", listOf("Poha"), 280, 8))),
            ),
            listOf("sweets"), listOf("walk"), "See a doctor",
        )
        val back = DietPlan.parse(p.toJson())
        assertEquals(1200, back.kcal)                       // floor enforced on parse
        assertEquals("Oats", back.meal("breakfast", 0)!!.items.first())
        assertEquals("Poha", back.meal("breakfast", 1)!!.items.first())
        assertEquals("Oats", back.meal("breakfast", 2)!!.items.first())
        assertEquals("08:30", back.timeFor("breakfast"))
        assertTrue(back.render().contains("Day A"))
    }
}
