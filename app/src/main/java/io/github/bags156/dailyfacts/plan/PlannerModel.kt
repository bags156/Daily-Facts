package io.github.bags156.dailyfacts.plan

import io.github.bags156.dailyfacts.food.FoodDb
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** Which meal a recipe is for, and its share of the day's calories. */
enum class Meal(val label: String, val share: Double) {
    Breakfast("Breakfast", 0.25), Lunch("Lunch", 0.30), Dinner("Dinner", 0.35);

    companion object {
        fun of(s: String): Meal = entries.first { it.name.equals(s, ignoreCase = true) }
    }
}

/** Something you buy: a package size, an estimated Walmart price, and the USDA food its nutrients come from. */
data class ShopItem(
    val key: String,
    val name: String,
    val food: String?,
    val packG: Double,
    val price: Double,
    val section: String,
    val query: String,
    /** Usually already in the kitchen (oil, spices): charged by the amount used, listed to check. */
    val pantry: Boolean,
    /** Keeps for weeks (shelf-stable, frozen, root vegetables). */
    val keeps: Boolean,
    /** Sold one at a time (avocados, peppers). */
    val each: Boolean,
    /** How amounts read in a recipe: "egg"/"eggs", 50 g each. */
    val unit: Measure? = null,
    /** How it reads in an ingredient list: "salmon fillets". */
    val label: String = name.substringBefore(","),
) {
    /** An ingredient line: "1½ cups brown rice", "3 eggs", "12 oz boneless skinless chicken thighs". */
    fun line(g: Double): String {
        val a = amount(g)
        val u = unit
        return if (u != null && u.one !in MEASURES && a != "a little") a else "$a $label"
    }

    data class Measure(val one: String, val many: String, val grams: Double)

    /** [g] grams as a cook would measure it: "1½ cups", "3 eggs", "6 oz". */
    fun amount(g: Double): String {
        var u = unit
        if (u != null) {
            // Big spoonfuls read better as the next measure up: 15 tsp is 5 tbsp, 12 tbsp is ¾ cup.
            val word = u.one.substringBefore(" ")
            val rest = u.one.substringAfter(" ", "").let { if (it.isEmpty()) "" else " $it" }
            if (word == "tsp" && g / u.grams >= 3) u = Measure("tbsp$rest", "tbsp$rest", u.grams * 3)
            if (u.one.startsWith("tbsp") && g / u.grams >= 8) u = Measure("cup$rest", "cups$rest", u.grams * 16)
            val n = g / u.grams
            val q = when {
                n < 0.2 -> return "a little"
                n < 4 -> Math.round(n * 4) / 4.0
                n < 10 -> Math.round(n * 2) / 2.0
                else -> Math.round(n).toDouble()
            }
            return "${frac(q)} ${if (q > 1) u.many else u.one}"
        }
        val oz = g / 28.3495
        return if (oz >= 16) "${frac(Math.round(oz / 16 * 4) / 4.0)} lb" else "${frac(Math.round(oz * 2) / 2.0)} oz"
    }

    companion object {
        /** Units that measure an item rather than count it. */
        val MEASURES = setOf(
            "can", "cup", "cup dry", "cup shredded", "cup chopped", "cup grated", "tbsp", "tbsp chopped", "tbsp grated", "tsp", "tsp grated",
            "slice", "clove", "stalk",
        )

        fun frac(q: Double): String {
            val whole = q.toInt()
            val part = when (Math.round((q - whole) * 4).toInt()) {
                1 -> "¼"; 2 -> "½"; 3 -> "¾"; 4 -> return (whole + 1).toString()
                else -> ""
            }
            return if (whole == 0 && part.isNotEmpty()) part else "$whole$part"
        }
    }
}

data class Ingredient(val item: String, val g: Double)

data class Recipe(
    val id: String,
    val name: String,
    val meal: Meal,
    val cuisine: String,
    val minutes: Int,
    val protein: String,
    val tags: Set<String>,
    val ingredients: List<Ingredient>,
    val steps: List<String>,
    val blurb: String,
) {
    val veg: Boolean get() = "veg" in tags
    val fish: Boolean get() = "fish" in tags
    /** Good as the next day's lunch. */
    val batch: Boolean get() = "batch" in tags
}

class PlannerData(val items: Map<String, ShopItem>, val recipes: List<Recipe>, val pricesAsOf: String) {
    private val byId = recipes.associateBy { it.id }

    fun recipe(id: String): Recipe? = byId[id]

    fun of(meal: Meal): List<Recipe> = recipes.filter { it.meal == meal }

    companion object {
        fun parse(json: String): PlannerData {
            val o = JSONObject(json)
            val items = o.getJSONArray("items").let { a ->
                (0 until a.length()).map { i ->
                    val it = a.getJSONObject(i)
                    ShopItem(
                        key = it.getString("key"),
                        name = it.getString("name"),
                        food = it.optString("food").takeIf { f -> f.isNotBlank() && f != "null" },
                        packG = it.getDouble("packG"),
                        price = it.getDouble("price"),
                        section = it.getString("section"),
                        query = it.getString("query"),
                        pantry = it.optBoolean("pantry"),
                        keeps = it.optBoolean("keeps"),
                        each = it.optBoolean("each"),
                        unit = it.optJSONArray("unit")?.let { u -> ShopItem.Measure(u.getString(0), u.getString(1), u.getDouble(2)) },
                        label = it.optString("label").ifBlank { it.getString("name").substringBefore(",") },
                    )
                }
            }.associateBy { it.key }
            val recipes = o.getJSONArray("recipes").let { a ->
                (0 until a.length()).map { i ->
                    val r = a.getJSONObject(i)
                    Recipe(
                        id = r.getString("id"),
                        name = r.getString("name"),
                        meal = Meal.of(r.getString("meal")),
                        cuisine = r.getString("cuisine"),
                        minutes = r.getInt("minutes"),
                        protein = r.getString("protein"),
                        tags = r.getJSONArray("tags").strings().toSet(),
                        ingredients = r.getJSONArray("ingredients").let { ia ->
                            (0 until ia.length()).map { j -> ia.getJSONObject(j).let { Ingredient(it.getString("item"), it.getDouble("g")) } }
                        },
                        steps = r.getJSONArray("steps").strings(),
                        blurb = r.optString("blurb"),
                    )
                }
            }
            return PlannerData(items, recipes, o.optString("pricesAsOf"))
        }

        private fun JSONArray.strings(): List<String> = (0 until length()).map { getString(it) }
    }
}

/** Nutrients in one standard serving of each recipe, from the USDA foods its ingredients name. */
class Nutrition(data: PlannerData, db: FoodDb) {
    private val byDesc = db.foods.associateBy { it.description }

    /** Foods the planner data names that the database doesn't have (should be none). */
    val missing: List<String> = data.items.values.mapNotNull { it.food }.filter { it !in byDesc }

    private val perServing: Map<String, Map<String, Double>> = data.recipes.associate { r ->
        val sum = HashMap<String, Double>()
        for (ing in r.ingredients) {
            val food = data.items[ing.item]?.food?.let { byDesc[it] } ?: continue
            food.nutrientsFor(ing.g).forEach { (k, v) -> sum[k] = (sum[k] ?: 0.0) + v }
        }
        r.id to sum
    }

    fun of(id: String): Map<String, Double> = perServing[id].orEmpty()

    fun kcal(id: String): Double = of(id)["kcal"] ?: 0.0
}

/** What to plan and for whom. */
data class PlanSettings(
    val budget: Double = 125.0,
    val people: Int = 2,
    val dinners: Int = 5,
    val lunches: Int = 5,
    val breakfastDays: Int = 7,
    /** How many different breakfasts to rotate through. */
    val breakfastKinds: Int = 3,
    /** Foods to leave out ("mushrooms", "pork", "fish"). */
    val avoid: List<String> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject()
        .put("budget", budget).put("people", people).put("dinners", dinners).put("lunches", lunches)
        .put("breakfastDays", breakfastDays).put("breakfastKinds", breakfastKinds).put("avoid", JSONArray(avoid))

    companion object {
        fun fromJson(o: JSONObject?): PlanSettings {
            if (o == null) return PlanSettings()
            return PlanSettings(
                budget = o.optDouble("budget", 125.0).coerceIn(20.0, 1000.0),
                people = o.optInt("people", 2).coerceIn(1, 8),
                dinners = o.optInt("dinners", 5).coerceIn(0, 7),
                lunches = o.optInt("lunches", 5).coerceIn(0, 7),
                breakfastDays = o.optInt("breakfastDays", 7).coerceIn(0, 7),
                breakfastKinds = o.optInt("breakfastKinds", 3).coerceIn(1, 4),
                avoid = o.optJSONArray("avoid")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
            )
        }
    }
}

/**
 * One planned meal. [day] counts from the plan's Monday. [leftoverOf] is the day whose dinner this lunch is
 * the leftovers of. [portion] is your serving (the others eat one standard serving each).
 */
data class Slot(
    val meal: Meal,
    val day: Int,
    val recipeId: String,
    val portion: Double,
    val leftoverOf: Int? = null,
    val locked: Boolean = false,
) {
    val key: String get() = "${meal.name}-$day"

    fun toJson(): JSONObject = JSONObject().put("m", meal.name).put("d", day).put("r", recipeId).put("p", portion)
        .apply { leftoverOf?.let { put("lo", it) }; if (locked) put("k", true) }

    companion object {
        fun fromJson(o: JSONObject) = Slot(
            Meal.of(o.getString("m")), o.getInt("d"), o.getString("r"), o.optDouble("p", 1.0),
            if (o.has("lo")) o.getInt("lo") else null, o.optBoolean("k"),
        )
    }
}

data class WeekPlan(
    val weekStart: LocalDate,
    val slots: List<Slot>,
    val settings: PlanSettings,
    val seed: Long,
    /** Shopping items checked off. */
    val bought: Set<String> = emptySet(),
    /** Planned meals already added to the log. */
    val logged: Set<String> = emptySet(),
    /** Grams of staples left from last week's shopping that this week uses first. */
    val onHand: Map<String, Double> = emptyMap(),
) {
    fun date(day: Int): LocalDate = weekStart.plusDays(day.toLong())

    fun toJson(): JSONObject = JSONObject()
        .put("week", weekStart.toString()).put("seed", seed).put("settings", settings.toJson())
        .put("slots", JSONArray(slots.map { it.toJson() })).put("bought", JSONArray(bought.toList())).put("logged", JSONArray(logged.toList()))
        .put("onHand", JSONObject().apply { onHand.forEach { (k, v) -> put(k, Math.round(v).toDouble()) } })

    companion object {
        fun fromJson(o: JSONObject) = WeekPlan(
            weekStart = LocalDate.parse(o.getString("week")),
            slots = o.getJSONArray("slots").let { a -> (0 until a.length()).map { Slot.fromJson(a.getJSONObject(it)) } },
            settings = PlanSettings.fromJson(o.optJSONObject("settings")),
            seed = o.optLong("seed"),
            bought = o.optJSONArray("bought")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }.orEmpty(),
            logged = o.optJSONArray("logged")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }.orEmpty(),
            onHand = o.optJSONObject("onHand")?.let { h -> h.keys().asSequence().associateWith { h.getDouble(it) } }.orEmpty(),
        )

        /** The Monday the next plan starts: this week's through Thursday, next week's from Friday on. */
        fun nextWeekStart(today: LocalDate): LocalDate =
            if (today.dayOfWeek.value >= DayOfWeek.FRIDAY.value) today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
            else today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    }
}
