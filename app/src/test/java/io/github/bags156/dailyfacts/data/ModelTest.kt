package io.github.bags156.dailyfacts.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelTest {
    private val will = Profile(sex = "m", age = 35, ft = 5, inch = 10, wt = 220.0, goal = 190.0, pace = 1.0)

    @Test
    fun planMatchesMifflinStJeor() {
        val p = plan(will, 220.0)
        // 10*99.79 + 6.25*177.8 - 5*35 + 5 = 1939.15; x1.2 = 2327 -> 2330
        assertEquals(1939.15, p.bmr, 0.01)
        assertEquals(2330, p.maintenance)
        assertEquals(1830, p.budget)
        assertEquals(500, p.deficit)
        assertEquals(1.0, p.paceLb, 1e-9)
        assertEquals(30.0, p.weeksToGoal, 1e-9)
        assertEquals(150, p.proteinG)
        assertFalse(p.held)
    }

    @Test
    fun budgetNeverGoesBelowTheFloor() {
        val small = Profile(sex = "f", age = 60, ft = 5, inch = 0, wt = 150.0, goal = 120.0, pace = 1.5)
        val p = plan(small, 150.0)
        assertEquals(1200, p.budget)
        assertTrue(p.held)
        assertTrue(p.paceLb < 1.5)
    }

    @Test
    fun goalBelowHealthyBmiIsRejected() {
        assertEquals(129, minGoal(will))
        assertNotNull(checkPlan(will.copy(goal = 120.0)))
        assertNull(checkPlan(will))
        assertNotNull(checkPlan(will.copy(goal = 230.0)))
    }

    @Test
    fun exerciseCountsOnlyTheExtraBurn() {
        // Brisk walk, 100 kg, 30 min: (4.3 - 1) * 100 * 0.5 = 165
        assertEquals(165, exerciseKcal(4.3, 100.0, 30))
    }

    @Test
    fun trendAveragesTheLastSevenDays() {
        val t = trend(listOf(Weigh("2026-11-01", 220.0), Weigh("2026-11-04", 218.0), Weigh("2026-11-09", 216.0)))
        assertEquals(220.0, t[0].avg, 1e-9)
        assertEquals(219.0, t[1].avg, 1e-9)
        assertEquals(217.0, t[2].avg, 1e-9) // 11-04 and 11-09 are within 7 days
        val rate = recentRate(t)
        assertNotNull(rate)
    }

    @Test
    fun roundTripsItsOwnFile() {
        val d = AppData(
            profile = will,
            weights = listOf(Weigh("2026-11-30", 219.4)),
            days = mapOf("2026-11-30" to Day(food = listOf(Food("a", "Toast", 120, 4, "Breakfast", est = true)), water = 24, steps = 4000, stepsManual = true)),
        )
        val back = AppData.parse(d.toJson().toString())
        assertEquals(d, back)
    }

    @Test
    fun importsTheWebVersionSignedIn() {
        val web = """
            {"profile":{"sex":"m","age":35,"ft":5,"inch":10,"wt":230,"goal":190,"pace":1,"steps":6000,"water":96,"cup":12,"created":"2026-11-30"},
             "weights":{"list":[{"d":"2026-11-30","w":230}]},
             "m-2026-11":{"days":{"2026-11-30":{"f":[{"i":"x1","n":"Turkey sandwich","k":520,"p":32,"m":"Lunch","e":0}],"a":[{"i":"y","n":"Walk, brisk","min":30,"k":140}],"w":24,"s":5000}}}}
        """.trimIndent()
        val d = AppData.parse(web)
        assertEquals(230.0, d.profile!!.wt, 1e-9)
        assertEquals(1, d.weights.size)
        val day = d.day("2026-11-30")
        assertEquals(520, day.eaten)
        assertEquals(140, day.burned)
        assertEquals(24, day.water)
        assertEquals(5000, day.steps)
    }

    @Test
    fun importsTheWebVersionBrowserOnly() {
        val web = """
            {"profile":{"sex":"f","age":40,"ft":5,"inch":5,"wt":180,"goal":150,"pace":0.5},
             "weights":[{"d":"2026-11-29","w":180.4},{"d":"2026-11-30","w":180}],
             "months":{"m-2026-11":{"2026-11-30":{"f":[{"i":"a","n":"Salad","k":300,"p":20,"m":"Dinner","e":1}],"a":[],"w":0,"s":0}}}}
        """.trimIndent()
        val d = AppData.parse(web)
        assertEquals("f", d.profile!!.sex)
        assertEquals(2, d.weights.size)
        assertTrue(d.day("2026-11-30").food.single().est)
    }

    @Test
    fun mergeKeepsWhatIsAlreadyHere() {
        val mine = AppData(days = mapOf("2026-11-30" to Day(water = 48)), weights = listOf(Weigh("2026-11-30", 219.0)))
        val theirs = AppData(
            profile = will,
            days = mapOf("2026-11-30" to Day(water = 12), "2026-11-29" to Day(steps = 3000)),
            weights = listOf(Weigh("2026-11-30", 230.0), Weigh("2026-11-29", 230.5)),
        )
        val m = mine.mergedWith(theirs)
        assertEquals(48, m.day("2026-11-30").water)
        assertEquals(3000, m.day("2026-11-29").steps)
        assertEquals(219.0, m.weights.first { it.date == "2026-11-30" }.lb, 1e-9)
        assertEquals(2, m.weights.size)
        assertEquals(will, m.profile)
    }

    @Test
    fun recentFoodsAreDistinctAndNewestFirst() {
        val days = mapOf(
            "2026-11-29" to Day(food = listOf(Food("1", "Apple", 95, 0, "Snacks"), Food("2", "Toast", 120, 4, "Breakfast"))),
            "2026-11-30" to Day(food = listOf(Food("3", "apple", 95, 0, "Snacks"))),
        )
        val r = recentFoods(days)
        assertEquals(listOf("apple", "Toast"), r.map { it.name })
    }

    @Test
    fun mealFollowsTheClock() {
        assertEquals("Breakfast", autoMeal(7, 30))
        assertEquals("Lunch", autoMeal(12, 0))
        assertEquals("Snacks", autoMeal(15, 30))
        assertEquals("Dinner", autoMeal(18, 45))
    }

    @Test
    fun watersCountTowardTheWaterGoalHoweverTheyWereLogged() {
        fun f(name: String, kcal: Int, grams: Double? = null, portion: String? = null, waterOz: Double = 0.0) =
            Food(newId(), name, kcal, 0, "Lunch", grams = grams, portion = portion, waterOz = waterOz)
        val day = Day(
            water = 24,
            food = listOf(
                f("Water, carbonated, flavored", 0, 360.0, "1 can", waterOz = 12.2), // logged on this version
                f("Water, carbonated, flavored", 0, 360.0, "1 can"), // logged before water was worked out at logging time
                f("Lime LaCroix", 0), // typed in by hand
                f("LaCroix Lime Sparkling Water", 0, 355.0, "1 serving (12 fl oz (355 mL))"), // scanned
                f("Water, tap", 0, 453.6, "16 oz"),
                f("Coffee, NS as to type", 2, 360.0, "1 cup"),
                f("Beverages, carbonated, low calorie, other than cola or pepper, with aspartame, contains caffeine", 0, 355.0, "1 can (12 fl oz)"),
                f("Hard seltzer", 100, 360.0, "1 can"),
                f("Watermelon, raw", 46, 152.0, "1 cup"),
            ),
        )
        assertEquals(12 + 12 + 12 + 12 + 16, day.drinkWater)
        assertEquals(24 + 64, day.waterTotal)
    }
}
