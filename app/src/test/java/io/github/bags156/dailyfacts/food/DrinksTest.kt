package io.github.bags156.dailyfacts.food

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DrinksTest {
    private val db: FoodDb? = listOf("src/main/assets/foods.dat", "app/src/main/assets/foods.dat").map { File(it) }.firstOrNull { it.exists() }
        ?.inputStream()?.let { FoodDb.load(it) }

    @Test
    fun espressoDrinksBecomeTheirParts() {
        val (rest, parts) = FoodParser.drinkRecipes("cortado")
        assertEquals("", rest)
        assertEquals(listOf("espresso" to 2.0, "whole milk" to 2.0), parts.map { it.query to it.amount })
        assertTrue(parts.all { it.text == "cortado" && it.unit == "fl oz" })

        val (rest2, two) = FoodParser.drinkRecipes("2 oat milk cortados and a croissant")
        assertEquals("a croissant", rest2)
        assertEquals(listOf("espresso" to 4.0, "oat milk" to 4.0), two.map { it.query to it.amount })

        assertEquals("skim milk", FoodParser.drinkRecipes("flat white with skim milk").second[1].query)
        assertEquals(4.0, FoodParser.drinkRecipes("a flat white").second[1].amount!!, 0.0)
        assertTrue(FoodParser.drinkRecipes("latte").second.isEmpty())
    }

    @Test
    fun aCortadoIsAboutFortyCalories() {
        val db = db ?: return
        val kcal = FoodParser.drinkRecipes("cortado").second.sumOf { p ->
            val f = db.search(p.query, 1, p.unit).first()
            assertTrue(f.description, f.description.startsWith(if (p.query == "espresso") "Coffee, espresso" else "Milk"))
            f.nutrientsFor(FoodParser.resolve(f, p).grams)["kcal"] ?: 0.0
        }
        assertEquals(42.0, kcal, 10.0)
        val oat = FoodParser.drinkRecipes("oat milk cortado").second[1]
        assertTrue(db.search(oat.query, 1, oat.unit).first().description.lowercase().contains("oat"))
    }
}
