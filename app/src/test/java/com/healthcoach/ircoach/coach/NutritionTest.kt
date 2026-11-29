package com.healthcoach.ircoach.coach

import com.healthcoach.ircoach.data.Activity
import com.healthcoach.ircoach.data.FoodItem
import com.healthcoach.ircoach.data.Meal
import com.healthcoach.ircoach.data.Nutrients
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class NutritionTest {
    private val slots = mapOf("breakfast" to LocalTime.of(9, 0), "lunch" to LocalTime.of(13, 0), "dinner" to LocalTime.of(20, 0))
    private fun meal(time: String, type: String, kcal: Int, protein: Double = 0.0) =
        Meal(time, type, listOf(FoodItem("x", "1", kcal)), kcal, "healthy", Nutrients(proteinG = protein, fibreG = 5.0))

    @Test fun targetsRespectFloorAndScaleWithWeight() {
        val t = Nutrition.defaultTargets(70.0, 900)
        assertEquals(1200, t.kcal)
        assertEquals(84, t.proteinG)
        assertEquals(2450, t.waterMl)
    }

    @Test fun remainingSubtractsAndClamps() {
        val t = Nutrition.defaultTargets(70.0, 1500)
        val r = Nutrition.remaining(t, listOf(meal("09:00", "breakfast", 400, 20.0)), 500)
        assertEquals(1100, r.kcal)
        assertEquals(64, r.proteinG)
        assertEquals(1950, r.waterMl)
        val over = Nutrition.remaining(t, listOf(meal("09:00", "lunch", 2000)), 0)
        assertEquals(0, over.kcal); assertTrue(over.over)
    }

    @Test fun workoutRaisesTargets() {
        val t = Nutrition.defaultTargets(70.0, 1500)
        val a = Activity(LocalDate.now(), 9000, 600, 420, 60, 45)
        val adj = Nutrition.adjustForActivity(t, a)
        assertEquals(1800, adj.kcal)      // +300 (half of 600)
        assertEquals(t.waterMl + 500, adj.waterMl)
    }

    @Test fun nextMealAfterBreakfastIsLunchAtLeast3hLater() {
        val t = Nutrition.defaultTargets(70.0, 1500)
        val meals = listOf(meal("10:30", "breakfast", 350, 15.0))
        val n = Nutrition.nextMeal(LocalTime.of(11, 0), meals, Nutrition.remaining(t, meals, 0), slots)
        assertEquals("lunch", n.slot)
        assertTrue(n.time!! >= LocalTime.of(13, 30))
        assertNotNull(n.idea)
    }

    @Test fun nothingSuggestedWhenOverTarget() {
        val t = Nutrition.defaultTargets(70.0, 1200)
        val meals = listOf(meal("09:00", "breakfast", 1300))
        val n = Nutrition.nextMeal(LocalTime.of(12, 0), meals, Nutrition.remaining(t, meals, 0), slots)
        assertEquals("none", n.slot); assertNull(n.time)
    }

    @Test fun hydrationPaceAndMessages() {
        assertEquals(0, Nutrition.hydrationPace(2800, LocalTime.of(6, 0)))
        assertEquals(1400, Nutrition.hydrationPace(2800, LocalTime.of(14, 0)))
        assertEquals(2800, Nutrition.hydrationPace(2800, LocalTime.of(22, 0)))
        assertTrue(Nutrition.hydrationMessage(200, 2800, LocalTime.of(14, 0)).contains("Behind"))
        assertTrue(Nutrition.hydrationMessage(2800, 2800, LocalTime.of(14, 0)).contains("done"))
    }
}
