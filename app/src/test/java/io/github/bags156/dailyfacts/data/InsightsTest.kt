package io.github.bags156.dailyfacts.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class InsightsTest {
    private val today = LocalDate.of(2026, 11, 30)
    private val will = Profile(sex = "m", age = 35, ft = 5, inch = 10, wt = 220.0, goal = 190.0, pace = 1.0, steps = 6000, water = 96)

    private fun food(kcal: Int, protein: Int, n: Map<String, Double>) =
        Food(newId(), "Test food", kcal, protein, "Lunch", nutrients = n + mapOf("kcal" to kcal.toDouble(), "pro" to protein.toDouble()))

    private fun week(day: Day) = AppData(profile = will, days = (1..7).associate { today.minusDays(it.toLong()).toString() to day })

    @Test
    fun flagsLowProteinFiberAndHighSodium() {
        val day = Day(
            food = listOf(food(1800, 60, mapOf("fib" to 10.0, "na" to 3500.0, "sat" to 15.0, "k" to 3500.0, "ca" to 1000.0, "mg" to 450.0))),
            water = 90, steps = 6500,
        )
        val f = insights(week(day), today)
        val keys = f.map { it.key }
        assertTrue(keys.toString(), "pro" in keys)
        assertTrue(keys.toString(), "fib" in keys)
        assertTrue(keys.toString(), "na" in keys)
        assertEquals(Level.Act, f.first().level)
        assertTrue("steps-ok" in keys)
    }

    @Test
    fun warnsWhenEatingUnderTheFloor() {
        val f = insights(week(Day(food = listOf(food(1100, 150, emptyMap())))), today)
        assertTrue(f.any { it.key == "kcal-low" && it.level == Level.Act })
    }

    @Test
    fun handTypedFoodsDontJudgeVitamins() {
        val typed = Day(food = listOf(Food(newId(), "Sandwich", 1800, 150, "Lunch")))
        val f = insights(week(typed), today)
        assertTrue(f.any { it.key == "coverage" })
        assertTrue(f.none { it.key == "micro" || it.key == "fib" })
    }

    @Test
    fun shortSleepIsNoticed() {
        val f = insights(week(Day(food = listOf(food(1800, 150, emptyMap())), sleepMin = 330)), today)
        assertTrue(f.any { it.key == "sleep" })
    }

    @Test
    fun targetsFollowAgeAndSex() {
        val pl = plan(will, 220.0)
        val t = targets(will, pl)
        assertEquals(38.0, t.getValue("fib").amount, 0.0)
        assertEquals(TargetKind.AtMost, t.getValue("na").kind)
        val older = will.copy(sex = "f", age = 60)
        val t2 = targets(older, plan(older, 200.0))
        assertEquals(1200.0, t2.getValue("ca").amount, 0.0)
        assertEquals(8.0, t2.getValue("fe").amount, 0.0)
    }

    @Test
    fun totalsKeepHandTypedCaloriesSeparate() {
        val t = nutrientTotals(listOf(food(500, 30, mapOf("fib" to 8.0)), Food(newId(), "Typed", 500, 20, "Dinner")))
        assertEquals(1000.0, t["kcal"], 1e-9)
        assertEquals(50.0, t["pro"], 1e-9)
        assertEquals(8.0, t["fib"], 1e-9)
        assertEquals(0.5, t.coverage, 1e-9)
    }
}
