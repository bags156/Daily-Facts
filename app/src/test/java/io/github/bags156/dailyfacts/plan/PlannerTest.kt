package io.github.bags156.dailyfacts.plan

import io.github.bags156.dailyfacts.data.Profile
import io.github.bags156.dailyfacts.data.plan
import io.github.bags156.dailyfacts.data.targets
import io.github.bags156.dailyfacts.food.FoodDb
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

class PlannerTest {
    private fun asset(name: String) = listOf("src/main/assets/$name", "app/src/main/assets/$name").map { File(it) }.firstOrNull { it.exists() }

    private val db: FoodDb? = asset("foods.dat")?.inputStream()?.let { FoodDb.load(it) }
    private val data: PlannerData = PlannerData.parse(asset("planner.json")!!.readText())
    private val me = Profile(sex = "m", age = 35, ft = 5, inch = 10, wt = 220.0, goal = 190.0, pace = 1.0)
    private val monday = LocalDate.of(2027, 1, 4)

    private fun planner(prices: Map<String, Double> = emptyMap()): Planner? {
        val db = db ?: return null
        val pl = plan(me, me.wt)
        return Planner(data, Nutrition(data, db), targets(me, pl), pl.budget, prices)
    }

    @Test
    fun everyRecipeUsesItemsTheListKnows() {
        for (r in data.recipes) for (i in r.ingredients) assertTrue("${r.id}: ${i.item}", i.item in data.items)
        assertTrue(data.of(Meal.Dinner).size >= 15)
        assertTrue(data.of(Meal.Lunch).size >= 8)
        assertTrue(data.of(Meal.Breakfast).size >= 6)
    }

    @Test
    fun everyFoodNamedIsInTheDatabase() {
        val db = db ?: return
        assertEquals(emptyList<String>(), Nutrition(data, db).missing)
    }

    @Test
    fun aWeekForTwoFitsTheBudgetAndTheMeals() {
        val p = planner() ?: return
        val s = PlanSettings(budget = 125.0, people = 2, dinners = 5, lunches = 5, breakfastDays = 7, breakfastKinds = 3)
        val week = p.plan(s, monday, seed = 1)
        assertEquals(5, week.slots.count { it.meal == Meal.Dinner })
        assertEquals(5, week.slots.count { it.meal == Meal.Lunch })
        assertEquals(7, week.slots.count { it.meal == Meal.Breakfast })
        assertEquals(3, week.slots.filter { it.meal == Meal.Breakfast }.map { it.recipeId }.distinct().size)
        val dinners = week.slots.filter { it.meal == Meal.Dinner }.map { it.recipeId }
        assertEquals("no dinner twice", dinners.size, dinners.distinct().size)

        val list = p.shoppingList(week.slots, 2)
        assertTrue("checkout ${list.checkout}", list.checkout <= 125.0)
        assertTrue(list.toBuy.size >= 15)

        val cov = p.coverage(week.slots).associateBy { it.key }
        assertTrue("protein ${cov["pro"]!!.ratio}", cov["pro"]!!.ratio >= 0.75)
        assertTrue("fiber ${cov["fib"]!!.ratio}", cov["fib"]!!.ratio >= 0.8)
        assertTrue("sodium ${cov["na"]!!.ratio}", cov["na"]!!.ratio <= 1.1)
        // Portions are aimed at the calorie budget: the planned meals bring about 90% of it.
        val kcal = cov["kcal"]!!.ratio
        assertTrue("calories $kcal", kcal in 0.85..1.12)
    }

    @Test
    fun aTighterBudgetCostsLess() {
        val p = planner() ?: return
        val rich = p.shoppingList(p.plan(PlanSettings(budget = 200.0), monday, 3).slots, 2).checkout
        val lean = p.shoppingList(p.plan(PlanSettings(budget = 95.0), monday, 3).slots, 2).checkout
        assertTrue("$lean vs $rich", lean <= rich)
        assertTrue("lean $lean", lean <= 100.0)
    }

    @Test
    fun theSameSeedGivesTheSamePlanAndANewSeedADifferentOne() {
        val p = planner() ?: return
        val a = p.plan(PlanSettings(), monday, 7)
        assertEquals(a.slots, p.plan(PlanSettings(), monday, 7).slots)
        val others = (8L..11L).map { p.plan(PlanSettings(), monday, it).slots }
        assertTrue(others.any { it != a.slots })
    }

    @Test
    fun leftoverLunchesAreLastNightsDinnerAndItKeeps() {
        val p = planner() ?: return
        repeat(6) { seed ->
            val week = p.plan(PlanSettings(), monday, seed.toLong())
            for (l in week.slots.filter { it.leftoverOf != null }) {
                val dinner = week.slots.first { it.meal == Meal.Dinner && it.day == l.leftoverOf }
                assertEquals(dinner.recipeId, l.recipeId)
                assertEquals(l.day - 1, dinner.day)
                assertTrue(data.recipe(dinner.recipeId)!!.batch)
            }
        }
    }

    @Test
    fun lockedMealsStayPut() {
        val p = planner() ?: return
        val first = p.plan(PlanSettings(), monday, 1)
        val keep = first.slots.map { if (it.key == "Dinner-2" || it.key == "Breakfast-0") it.copy(locked = true) else it }
        val again = p.plan(PlanSettings(), monday, 99, keep)
        assertEquals(first.slots.first { it.key == "Dinner-2" }.recipeId, again.slots.first { it.key == "Dinner-2" }.recipeId)
        assertEquals(first.slots.first { it.key == "Breakfast-0" }.recipeId, again.slots.first { it.key == "Breakfast-0" }.recipeId)
        assertTrue(again.slots.first { it.key == "Dinner-2" }.locked)
    }

    @Test
    fun foodsToAvoidAreLeftOut() {
        val p = planner() ?: return
        val noFish = p.plan(PlanSettings(avoid = listOf("fish")), monday, 2)
        assertTrue(noFish.slots.none { data.recipe(it.recipeId)!!.fish })
        val noPork = p.allowed(PlanSettings(avoid = listOf("pork")))
        assertTrue(noPork.none { it.id == "pork_tenderloin" })
        val noMushrooms = p.allowed(PlanSettings(avoid = listOf("peanuts")))
        assertTrue(noMushrooms.none { r -> r.ingredients.any { it.item == "peanut_butter" } })
        assertTrue(p.allowed(PlanSettings(avoid = listOf("eggs"))).none { r -> r.ingredients.any { it.item == "eggs" } })
    }

    @Test
    fun swappingChangesOnlyThatMeal() {
        val p = planner() ?: return
        val week = p.plan(PlanSettings(), monday, 4)
        val swapped = p.swap(week, "Dinner-0", 1)
        assertNotEquals(week.slots.first { it.key == "Dinner-0" }.recipeId, swapped.slots.first { it.key == "Dinner-0" }.recipeId)
        for (s in week.slots.filter { it.meal == Meal.Dinner && it.key != "Dinner-0" }) {
            assertEquals(s.recipeId, swapped.slots.first { it.key == s.key }.recipeId)
        }
        val b = p.swap(week, "Breakfast-0", 1)
        val was = week.slots.first { it.key == "Breakfast-0" }.recipeId
        assertTrue("every day with that breakfast changes", b.slots.none { it.meal == Meal.Breakfast && it.recipeId == was })
    }

    @Test
    fun theListBuysForEveryoneAndYourPricesWin() {
        val p = planner() ?: return
        val week = p.plan(PlanSettings(), monday, 5)
        val one = p.shoppingList(week.slots, 1).lines.associateBy { it.item.key }
        val two = p.shoppingList(week.slots, 2).lines.associateBy { it.item.key }
        for ((k, l) in one) assertTrue(k, two[k]!!.grams > l.grams * 1.6)
        val key = two.values.first { !it.item.pantry }.item.key
        val cheaper = planner(mapOf(key to 0.5))!!.shoppingList(week.slots, 2).lines.first { it.item.key == key }
        assertEquals(0.5, cheaper.price, 1e-9)
    }

    @Test
    fun aPlanSurvivesSavingAndLoading() {
        val p = planner() ?: return
        val week = p.plan(PlanSettings(avoid = listOf("pork")), monday, 6)
            .copy(bought = setOf("eggs"), logged = setOf("2027-01-04/Dinner"), onHand = mapOf("oats" to 900.0))
        val back = WeekPlan.fromJson(JSONObject(week.toJson().toString()))
        assertEquals(week, back)
    }

    @Test
    fun staplesLeftFromLastWeekAreUsedFirst() {
        val p = planner() ?: return
        val week = p.plan(PlanSettings(), monday, 1)
        val list = p.shoppingList(week.slots, 2)
        val staple = list.toBuy.first { it.item.keeps && it.left > it.grams }
        val next = p.shoppingList(week.slots, 2, list.leftovers)
        val again = next.lines.first { it.item.key == staple.item.key }
        assertEquals(0, again.packages)
        assertTrue(next.checkout < list.checkout)
        // Perishables are never carried over.
        assertTrue(list.leftovers.keys.all { data.items[it]!!.keeps })
    }

    @Test
    fun amountsReadLikeARecipe() {
        assertEquals("3 eggs", data.items["eggs"]!!.amount(150.0))
        assertEquals("1½ cups", data.items["spinach"]!!.amount(45.0))
        assertEquals("12 oz", data.items["chicken_thigh"]!!.amount(340.0))
        assertEquals("1½ lb", data.items["chicken_thigh"]!!.amount(680.0))
        assertEquals("1 can", data.items["black_beans"]!!.amount(240.0))
        assertEquals("½ tsp", data.items["cumin"]!!.amount(1.0))
        assertEquals("5 tbsp grated", data.items["ginger"]!!.amount(30.0))
        assertEquals("½ cup chopped cilantro", data.items["cilantro"]!!.line(8.0))
        assertEquals("1 serving", Planner.servings(0.95))
        assertEquals("1¼ servings", Planner.servings(1.25))
    }

    @Test
    fun aPlannedMealLogsYourPortion() {
        val p = planner() ?: return
        val week = p.plan(PlanSettings(), monday, 8)
        val dinner = week.slots.first { it.meal == Meal.Dinner }
        val f = p.food(dinner)
        assertEquals("Dinner", f.meal)
        assertTrue(f.name.startsWith(data.recipe(dinner.recipeId)!!.name))
        assertEquals(Math.round(f.nutrients["kcal"]!!).toInt(), f.kcal)
        assertTrue(f.nutrients.getValue("fib") > 0)
    }

    @Test
    fun lockingABreakfastKeepsItInTheRotation() {
        val p = planner() ?: return
        val week = p.plan(PlanSettings(), monday, 9)
        val sat = week.slots.first { it.key == "Breakfast-5" }
        val keep = week.slots.map { if (it.meal == Meal.Breakfast && it.recipeId == sat.recipeId) it.copy(locked = true) else it }
        val again = p.plan(PlanSettings(), monday, 123, keep)
        assertTrue(again.slots.any { it.meal == Meal.Breakfast && it.recipeId == sat.recipeId && it.locked })
    }

    @Test
    fun theNextPlanStartsThisMondayUntilFriday() {
        assertEquals(monday, WeekPlan.nextWeekStart(LocalDate.of(2027, 1, 7)))
        assertEquals(monday.plusDays(7), WeekPlan.nextWeekStart(LocalDate.of(2027, 1, 8)))
        assertEquals(monday, WeekPlan.nextWeekStart(monday))
    }
}
