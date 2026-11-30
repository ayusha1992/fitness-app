package com.healthcoach.ircoach.coach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DailyTest {
    private val plan = DietPlan(
        "s", 1500, 70,
        listOf(
            PlanDay("Day A", listOf(PlannedMeal("breakfast", "08:00", listOf("Moong chilla"), 300, 18, listOf("moong dal", "onion")))),
            PlanDay("Day B", listOf(PlannedMeal("breakfast", "08:00", listOf("Poha"), 280, 8))),
        ),
        emptyList(), emptyList(), "",
    )

    @Test fun morningGreetsWithFullName() {
        val t = Daily.morning("Asha Verma", plan, 0)!!
        assertTrue(t.contains("Asha Verma")); assertTrue(t.contains("Moong chilla"))
    }

    @Test fun eveningListsIngredientsAndFallsBackToDishes() {
        assertTrue(Daily.evening("Asha Verma", plan, 0)!!.contains("moong dal"))
        assertEquals(listOf("Poha"), plan.shoppingList(1))
        assertEquals(plan.shoppingList(0), plan.shoppingList(2))
    }

    @Test fun noPlanDaysGivesNull() {
        assertNull(Daily.morning("A B", plan.copy(days = emptyList()), 0))
    }

    @Test fun ingredientsRoundTrip() {
        assertEquals(listOf("moong dal", "onion"), DietPlan.parse(plan.toJson()).day(0)!!.meals[0].ingredients)
    }
}
