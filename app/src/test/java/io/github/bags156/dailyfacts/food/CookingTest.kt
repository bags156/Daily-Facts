package io.github.bags156.dailyfacts.food

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CookingTest {
    private fun ai(food: String) = ParsedItem(text = food, query = food, amount = 1.0)

    @Test
    fun putsBackCookingWordsTheAiDropped() {
        val typed = "1 biscuit 1 fried egg and 1 sausage patty"
        assertEquals("fried egg", FoodParser.keepCooking(ai("egg"), typed).query)
        assertEquals("fried egg", FoodParser.keepCooking(ai("egg"), typed).text)
        assertEquals("biscuit", FoodParser.keepCooking(ai("biscuit"), typed).query)
        assertEquals("sausage patty", FoodParser.keepCooking(ai("sausage patty"), typed).query)
        assertEquals("fried egg", FoodParser.keepCooking(ai("fried egg"), typed).query)
        assertEquals("rice", FoodParser.keepCooking(ai("rice"), "grilled chicken and rice").query)
        assertEquals("grilled chicken", FoodParser.keepCooking(ai("chicken"), "grilled chicken and rice").query)
        assertEquals("fried eggs", FoodParser.keepCooking(ai("eggs"), "2 eggs over easy").query)
        assertEquals("eggs fried", FoodParser.keepCooking(ai("eggs over easy"), "2 eggs over easy").query)
    }

    @Test
    fun aiPicksOnlyWinWithMoreOfYourWords() {
        assertTrue(FoodDb.coverage("Egg, whole, fried no added fat", "fried egg") > FoodDb.coverage("Egg, whole, cooked, hard-boiled", "fried egg"))
        assertEquals(FoodDb.coverage("Biscuit, NFS", "biscuit"), FoodDb.coverage("Biscuit, wheat", "biscuit"))
    }

    @Test
    fun eggsOverEasyAreFriedEggs() {
        val db = listOf("src/main/assets/foods.dat", "app/src/main/assets/foods.dat").map { File(it) }.firstOrNull { it.exists() }
            ?.inputStream()?.let { FoodDb.load(it) } ?: return
        val item = FoodParser.parseOne("2 eggs over easy")!!
        assertTrue(db.search(item.query, 1, item.unit).first().description.startsWith("Egg, whole, fried"))
        assertTrue(db.search("fried egg", 1).first().description.startsWith("Egg, whole, fried"))
    }
}
