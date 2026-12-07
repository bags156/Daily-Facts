package io.github.bags156.dailyfacts.food

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FoodLookupTest {
    private val db: FoodDb? by lazy {
        listOf("src/main/assets/foods.dat", "app/src/main/assets/foods.dat", "/home/claude/daily-facts/app/src/main/assets/foods.dat")
            .map { File(it) }.firstOrNull { it.exists() }?.inputStream()?.let { FoodDb.load(it) }
    }

    private fun lookup(text: String): List<Pair<String, Resolved>> {
        val d = db ?: return emptyList()
        return FoodParser.parse(text).map { item ->
            val f = d.search(item.query, 1, item.unit).first()
            f.description to FoodParser.resolve(f, item)
        }
    }

    @Test
    fun parsesAmountsUnitsAndLists() {
        val items = FoodParser.parse("2 large eggs, 1 1/2 cups white rice and a banana")
        assertEquals(listOf("eggs", "white rice", "banana"), items.map { it.query })
        assertEquals(2.0, items[0].amount!!, 1e-9)
        assertEquals("large", items[0].unit)
        assertEquals(1.5, items[1].amount!!, 1e-9)
        assertEquals("cup", items[1].unit)
        assertEquals(1.0, items[2].amount!!, 1e-9)
    }

    @Test
    fun keepsDishNamesWithAndTogether() {
        assertEquals(listOf("mac and cheese", "milk"), FoodParser.parse("mac and cheese and milk").map { it.query })
    }

    @Test
    fun readsWeightsAnywhere() {
        val it = FoodParser.parseOne("grilled chicken breast 6 oz")!!
        assertEquals("grilled chicken breast", it.query)
        assertEquals(170.1, it.grams!!, 0.1)
        assertNull(FoodParser.parseOne("   "))
    }

    @Test
    fun leadingAmounts() {
        assertEquals(0.5, leadingAmount("1/2 cup")!!, 1e-9)
        assertEquals(1.5, leadingAmount("1 1/2 cups")!!, 1e-9)
        assertEquals(1.0, leadingAmount("1 5.3 oz container")!!, 1e-9)
        assertNull(leadingAmount("Quantity not specified"))
    }

    @Test
    fun findsEverydayFoods() {
        if (db == null) return
        assertTrue(db!!.foods.size > 12000)
        val expected = mapOf(
            "a banana" to "Banana, raw",
            "coke" to "Soft drink, cola",
            "apple" to "Apple, raw",
            "big mac" to "Big Mac (McDonalds)",
            "chicken burrito bowl" to "Burrito bowl, chicken",
            "large latte" to "Coffee, Latte",
        )
        for ((text, desc) in expected) assertEquals(text, desc, lookup(text).single().first)
    }

    @Test
    fun portionsComeOutRealistic() {
        if (db == null) return
        val eggs = lookup("2 eggs").single().second
        assertEquals(100.0, eggs.grams, 15.0)
        val latte = lookup("large latte").single().second
        assertEquals(600.0, latte.grams, 1.0)
        val pizza = lookup("2 slices pepperoni pizza").single().second
        assertTrue(pizza.grams in 160.0..320.0)
        assertEquals("2 slices", pizza.label)
        val rice = lookup("1 cup white rice").single().second
        assertEquals(158.0, rice.grams, 20.0)
        val coke = lookup("coke").single().second
        assertEquals(372.0, coke.grams, 1.0)
    }

    @Test
    fun cookingMethodPicksTheRightChicken() {
        if (db == null) return
        val fried = lookup("fried chicken").single().first
        assertTrue(fried, "meatless" !in fried.lowercase() && "fried" in fried.lowercase())
        assertTrue("meatless" !in lookup("chicken").single().first.lowercase())
        assertEquals("Chicken breast, grilled without sauce, skin not eaten", lookup("grilled chicken breast").single().first)
        val breaded = lookup("breaded chicken breast").single()
        assertTrue(breaded.first, "coated" in breaded.first.lowercase() || "breaded" in breaded.first.lowercase())
        assertTrue(breaded.second.grams > 80)
        assertEquals("Coffee, NS as to type", lookup("drip coffee").single().first)
    }

    @Test
    fun theLastWordNamesTheFood() {
        if (db == null) return
        // A hamburger bun is a bun, not a hamburger served on one.
        val bun = lookup("1 hamburger bun").single()
        assertTrue(bun.first, bun.first.startsWith("Roll") && "hamburger bun" in bun.first)
        assertEquals(52.0, bun.second.grams, 10.0)
        assertTrue(lookup("bun").single().first.startsWith("Roll"))
        assertTrue(lookup("bagel with cream cheese").single().first.startsWith("Bagel"))
        assertEquals("Macaroni or noodles with cheese, Easy Mac type", lookup("mac and cheese").single().first)
        assertEquals("Barbecue sauce", lookup("2 tbsp bbq sauce").single().first)
        // A plain count is the usual size, not the miniature one.
        assertEquals(30.0, lookup("chocolate chip cookie").single().second.grams, 10.0)
    }

    @Test
    fun sparklingWatersMatchAndCountAsWater() {
        if (db == null) return
        fun food(text: String): io.github.bags156.dailyfacts.data.Food {
            val item = FoodParser.parseOne(text)!!
            val f = db!!.search(item.query, 1, item.unit).first()
            val r = FoodParser.resolve(f, item)
            return f.toFood(r.grams, r.label, "Lunch")
        }
        val lacroix = food("lime LaCroix")
        assertEquals("Water, carbonated, flavored", lacroix.name)
        assertEquals(0, lacroix.kcal)
        assertEquals(12.0, lacroix.waterOz, 0.5)
        assertEquals(24.0, food("2 lacroix").waterOz, 1.0)
        assertTrue(food("seltzer").name.startsWith("Water, carbonated"))
        assertEquals(16.0, food("16 oz water").waterOz, 0.01)
        assertEquals(0.0, food("drip coffee").waterOz, 0.0)
        assertEquals(0.0, food("diet coke").waterOz, 0.0)
        val hard = food("hard seltzer")
        assertEquals("Hard seltzer", hard.name)
        assertEquals(0.0, hard.waterOz, 0.0)
    }

    @Test
    fun aSaladIsLettuceNotDressing() {
        if (db == null) return
        for (t in listOf("salad", "1 bowl salad", "side salad", "a garden salad")) {
            val (name, r) = lookup(t).single()
            assertTrue("$t -> $name", name.startsWith("Lettuce, salad"))
            assertTrue("$t -> ${r.grams} g", r.grams < 300)
        }
        assertTrue(lookup("chicken salad").single().first.startsWith("Chicken or turkey salad"))
        assertTrue(lookup("salad dressing").single().first.startsWith("Salad dressing"))
        assertTrue(lookup("pepperoni pizza").single().first.startsWith("Pizza with pepperoni"))
    }
}
