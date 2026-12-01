package io.github.bags156.dailyfacts.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

val MEALS = listOf("Breakfast", "Lunch", "Dinner", "Snacks")

/** An activity and its approximate MET value (Compendium of Physical Activities). */
data class ActivityType(val name: String, val met: Double)

val ACTIVITIES = listOf(
    ActivityType("Walk, easy pace", 3.0),
    ActivityType("Walk, brisk", 4.3),
    ActivityType("Hike", 6.0),
    ActivityType("Bike, moderate", 6.8),
    ActivityType("Strength training", 3.5),
    ActivityType("Elliptical", 5.0),
    ActivityType("Jog", 8.3),
    ActivityType("Swim laps", 5.8),
    ActivityType("Yard or house work", 4.0),
)

fun newId(): String = UUID.randomUUID().toString().take(12)

private val DATE = Regex("""\d{4}-\d{2}-\d{2}""")
fun isDate(s: String) = DATE.matches(s)

private fun JSONObject.flag(key: String): Boolean = when (val v = opt(key)) {
    is Boolean -> v
    is Number -> v.toInt() != 0
    is String -> v == "true" || v == "1"
    else -> false
}

data class Profile(
    val sex: String = "m",
    val age: Int = 35,
    val ft: Int = 5,
    val inch: Int = 10,
    val wt: Double = 220.0,
    val goal: Double = 190.0,
    val pace: Double = 1.0,
    val steps: Int = 6000,
    val water: Int = 96,
    val cup: Int = 12,
    val created: String = "",
) {
    val heightIn: Int get() = ft * 12 + inch

    fun toJson(): JSONObject = JSONObject()
        .put("sex", sex).put("age", age).put("ft", ft).put("inch", inch)
        .put("wt", wt).put("goal", goal).put("pace", pace)
        .put("steps", steps).put("water", water).put("cup", cup).put("created", created)

    companion object {
        fun fromJson(o: JSONObject): Profile {
            val d = Profile()
            return Profile(
                sex = if (o.optString("sex") == "f") "f" else "m",
                age = o.optInt("age", d.age),
                ft = o.optInt("ft", d.ft),
                inch = o.optInt("inch", d.inch),
                wt = o.optDouble("wt", d.wt),
                goal = o.optDouble("goal", d.goal),
                pace = o.optDouble("pace", d.pace).let { if (it in 0.25..2.0) it else d.pace },
                steps = o.optInt("steps", d.steps),
                water = o.optInt("water", d.water),
                cup = o.optInt("cup", d.cup).coerceAtLeast(1),
                created = o.optString("created", ""),
            )
        }
    }
}

data class Food(
    val id: String,
    val name: String,
    val kcal: Int,
    val protein: Int,
    val meal: String,
    val est: Boolean = false,
    /** Grams eaten, when known. */
    val grams: Double? = null,
    /** The portion as eaten, e.g. "1 cup" or "2 large". */
    val portion: String? = null,
    /** USDA FoodData Central id when the food came from the database. */
    val fdcId: Int? = null,
    /** Nutrients for this portion, keyed as in [NUTRIENTS]. Empty for foods typed in by calories. */
    val nutrients: Map<String, Double> = emptyMap(),
    /** Fluid ounces this drink adds toward the water goal (plain, sparkling and flavored waters); 0 for everything else. */
    val waterOz: Double = 0.0,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("i", id).put("n", name).put("k", kcal).put("p", protein).put("m", meal).put("e", if (est) 1 else 0)
        .apply {
            grams?.let { put("g", Math.round(it * 10) / 10.0) }
            portion?.let { put("pt", it) }
            fdcId?.let { put("src", it) }
            if (waterOz > 0) put("wz", Math.round(waterOz * 10) / 10.0)
            if (nutrients.isNotEmpty()) {
                put("nu", JSONObject().apply { nutrients.forEach { (k, v) -> put(k, Math.round(v * 1000) / 1000.0) } })
            }
        }

    companion object {
        fun fromJson(o: JSONObject): Food {
            val nu = o.optJSONObject("nu")
            val nutrients = if (nu == null) emptyMap() else buildMap {
                for (k in nu.keys()) {
                    val v = nu.optDouble(k, Double.NaN)
                    if (k in NUTRIENT_BY_KEY && !v.isNaN() && v >= 0) put(k, v)
                }
            }
            return Food(
                id = o.optString("i").ifBlank { newId() },
                name = o.optString("n").take(120),
                kcal = o.optDouble("k", 0.0).roundToInt().coerceIn(0, 10000),
                protein = o.optDouble("p", 0.0).roundToInt().coerceIn(0, 1000),
                meal = o.optString("m").let { if (it in MEALS) it else "Snacks" },
                est = o.flag("e"),
                grams = o.optDouble("g", Double.NaN).takeIf { !it.isNaN() && it > 0 },
                portion = o.optString("pt").takeIf { it.isNotBlank() }?.take(80),
                fdcId = o.optInt("src", 0).takeIf { it > 0 },
                nutrients = nutrients,
                waterOz = o.optDouble("wz", 0.0).takeIf { !it.isNaN() }?.coerceIn(0.0, 200.0) ?: 0.0,
            )
        }
    }
}

/** Which logged drinks count toward the water goal. */
object Hydration {
    private val WATERS = Regex(
        """\b(water|seltzer|club soda|sparkling|carbonated|mineral|lacroix|la croix|bubly|spindrift|waterloo|topo chico|perrier|pellegrino|gerolsteiner|polar)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val NOT_WATER = Regex(
        """\b(coffee|tea|juice|broth|soup|stock|milk|tonic|coconut|hard seltzer|alcohol|alcoholic|beer|wine|vodka|rum|whiskey|cocktail|prepared with|diluted|made with|reconstituted|soda pop|soft drink|cola|pepper|ginger ale|lemon-lime|root beer|aspartame|saccharin|energy|vitamin water|enhanced, regular|corn syrup|sweetened with sugar|cider|lemonade|limeade|watermelon|chestnut|cress|convolvulus)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val CANNED = Regex("""\b(lacroix|la croix|bubly|spindrift|waterloo|polar)\b""", RegexOption.IGNORE_CASE)
    private val OZ = Regex("""(\d+(?:\.\d+)?)\s*(?:fl\.?\s*)?(?:oz|ounces?)\b""", RegexOption.IGNORE_CASE)

    /**
     * Fluid ounces toward the water goal: plain, sparkling, mineral and flavored waters with next to no calories.
     * Coffee, tea, soda (diet too), juice and milk don't count. The amount comes from the portion ("16 oz"), the
     * weight, an amount in the name ("Water 16 oz"), or a can for canned brands ("Lime LaCroix", typed in by hand).
     */
    fun waterOz(name: String, grams: Double?, kcal: Double, portion: String? = null): Double {
        if (!WATERS.containsMatchIn(name) || NOT_WATER.containsMatchIn(name)) return 0.0
        val g = grams?.takeIf { it > 0 }
        if (if (g != null) kcal / g * 100.0 > 6.0 else kcal > 10.0) return 0.0
        OZ.find(portion.orEmpty())?.takeIf { it.range.first == 0 }?.let { return it.groupValues[1].toDouble() }
        if (g != null) return Math.round(g / 29.57 * 10) / 10.0
        OZ.find(name)?.let { return it.groupValues[1].toDouble() }
        return if (CANNED.containsMatchIn(name)) 12.0 else 0.0
    }

    /** What a logged food adds toward water, for entries saved before this was worked out at logging time too. */
    fun of(f: Food): Double = if (f.waterOz > 0) f.waterOz else waterOz(f.name, f.grams, f.kcal.toDouble(), f.portion)
}

data class Workout(val id: String, val name: String, val minutes: Int, val kcal: Int) {
    fun toJson(): JSONObject = JSONObject().put("i", id).put("n", name).put("min", minutes).put("k", kcal)

    companion object {
        fun fromJson(o: JSONObject) = Workout(
            id = o.optString("i").ifBlank { newId() },
            name = o.optString("n").take(80),
            minutes = o.optInt("min", 0).coerceIn(0, 1440),
            kcal = o.optDouble("k", 0.0).roundToInt().coerceIn(0, 10000),
        )
    }
}

data class Day(
    val food: List<Food> = emptyList(),
    val workouts: List<Workout> = emptyList(),
    val water: Int = 0,
    val steps: Int = 0,
    /** True once steps were typed in by hand; Health Connect then leaves the day alone. */
    val stepsManual: Boolean = false,
    /** Minutes asleep the night before (from Health Connect), 0 when unknown. */
    val sleepMin: Int = 0,
) {
    val eaten: Int get() = food.sumOf { it.kcal }
    val protein: Int get() = food.sumOf { it.protein }
    val burned: Int get() = workouts.sumOf { it.kcal }

    /** Ounces of water from drinks logged as food (a LaCroix, a bottle of water). */
    val drinkWater: Int get() = food.sumOf { Hydration.of(it) }.roundToInt()

    /** Water toward the goal: cups tapped plus waters logged as food. */
    val waterTotal: Int get() = water + drinkWater
    val isEmpty: Boolean get() = food.isEmpty() && workouts.isEmpty() && water == 0 && steps == 0 && sleepMin == 0

    fun toJson(): JSONObject = JSONObject()
        .put("f", JSONArray().apply { food.forEach { put(it.toJson()) } })
        .put("a", JSONArray().apply { workouts.forEach { put(it.toJson()) } })
        .put("w", water).put("s", steps).put("sm", stepsManual)
        .apply { if (sleepMin > 0) put("sl", sleepMin) }

    companion object {
        fun fromJson(o: JSONObject): Day {
            val f = o.optJSONArray("f")
            val a = o.optJSONArray("a")
            return Day(
                food = f?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let { Food.fromJson(it) } } }.orEmpty()
                    .filter { it.name.isNotBlank() },
                workouts = a?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let { Workout.fromJson(it) } } }.orEmpty(),
                water = o.optDouble("w", 0.0).roundToInt().coerceIn(0, 1000),
                steps = o.optDouble("s", 0.0).roundToInt().coerceIn(0, 200000),
                stepsManual = o.flag("sm"),
                sleepMin = o.optInt("sl", 0).coerceIn(0, 24 * 60),
            )
        }
    }
}

data class Weigh(val date: String, val lb: Double) {
    fun toJson(): JSONObject = JSONObject().put("d", date).put("w", lb)

    companion object {
        fun fromJson(o: JSONObject): Weigh? {
            val d = o.optString("d")
            val w = o.optDouble("w", Double.NaN)
            return if (isDate(d) && w in 50.0..1000.0) Weigh(d, w) else null
        }
    }
}

data class AppData(
    val profile: Profile? = null,
    val weights: List<Weigh> = emptyList(),
    val days: Map<String, Day> = emptyMap(),
) {
    fun day(date: String): Day = days[date] ?: Day()

    fun withDay(date: String, f: (Day) -> Day): AppData = copy(days = days + (date to f(day(date))))

    fun toJson(): JSONObject = JSONObject()
        .put("v", 1)
        .put("profile", profile?.toJson() ?: JSONObject.NULL)
        .put("weights", JSONArray().apply { weights.sortedBy { it.date }.forEach { put(it.toJson()) } })
        .put("days", JSONObject().apply { days.toSortedMap().forEach { (k, v) -> if (!v.isEmpty) put(k, v.toJson()) } })

    /** Adds what [other] has that this doesn't: days not logged here, weigh-ins on new dates, a plan if none. */
    fun mergedWith(other: AppData): AppData {
        val merged = days.toMutableMap()
        for ((d, day) in other.days) {
            val mine = merged[d]
            if (mine == null || mine.isEmpty) merged[d] = day
        }
        val have = weights.map { it.date }.toSet()
        return AppData(
            profile = profile ?: other.profile,
            weights = (weights + other.weights.filter { it.date !in have }).sortedBy { it.date },
            days = merged,
        )
    }

    companion object {
        /**
         * Reads this app's own file, its export, and the web version's "Copy all data as JSON"
         * (both its signed-in shape, with m-YYYY-MM month documents, and its browser-only shape).
         */
        fun parse(text: String): AppData {
            val o = JSONObject(text.trim())
            val profile = o.optJSONObject("profile")?.let { Profile.fromJson(it) }
            val wArr = when (val w = o.opt("weights")) {
                is JSONArray -> w
                is JSONObject -> w.optJSONArray("list")
                else -> null
            }
            val weights = wArr?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { Weigh.fromJson(it) } } }
                .orEmpty().distinctBy { it.date }.sortedBy { it.date }
            val days = LinkedHashMap<String, Day>()
            fun addDays(obj: JSONObject?) {
                if (obj == null) return
                for (k in obj.keys()) if (isDate(k)) obj.optJSONObject(k)?.let { days[k] = Day.fromJson(it) }
            }
            addDays(o.optJSONObject("days"))
            o.optJSONObject("months")?.let { m -> for (k in m.keys()) addDays(m.optJSONObject(k)) }
            for (k in o.keys()) if (k.startsWith("m-")) addDays(o.optJSONObject(k)?.optJSONObject("days"))
            return AppData(profile, weights, days)
        }
    }
}

/* ---------- the plan ---------- */

data class Plan(
    val bmr: Double,
    val maintenance: Int,
    val budget: Int,
    val deficit: Int,
    val paceLb: Double,
    val held: Boolean,
    val floor: Int,
    val proteinG: Int,
    val weeksToGoal: Double,
    val kg: Double,
)

/**
 * Mifflin-St Jeor resting burn, x1.2 for a desk-job day, minus 500 kcal per pound a week,
 * never below 1,500 (men) / 1,200 (women). Uses [weightLb], the current trend weight, so
 * the budget comes down as the weight does.
 */
fun plan(p: Profile, weightLb: Double): Plan {
    val kg = weightLb * 0.453592
    val cm = p.heightIn * 2.54
    val bmr = 10 * kg + 6.25 * cm - 5 * p.age + if (p.sex == "f") -161 else 5
    val maintenance = (bmr * 1.2 / 10).roundToInt() * 10
    val floor = if (p.sex == "f") 1200 else 1500
    var budget = maintenance - (p.pace * 500).roundToInt()
    var held = false
    if (budget < floor) {
        budget = floor
        held = true
    }
    budget = (budget / 10.0).roundToInt() * 10
    val deficit = max(0, maintenance - budget)
    val pace = deficit * 7 / 3500.0
    val lose = max(0.0, weightLb - p.goal)
    return Plan(
        bmr = bmr,
        maintenance = maintenance,
        budget = budget,
        deficit = deficit,
        paceLb = pace,
        held = held,
        floor = floor,
        proteinG = (p.goal * 0.8 / 5).roundToInt() * 5,
        weeksToGoal = if (pace > 0) lose / pace else Double.POSITIVE_INFINITY,
        kg = kg,
    )
}

/** Lowest goal weight at a BMI of 18.5 for this height. */
fun minGoal(p: Profile): Int = ceil(18.5 * p.heightIn * p.heightIn / 703.0).toInt()

/** Null when the plan is usable, otherwise what to fix. */
fun checkPlan(p: Profile): String? = when {
    p.age !in 18..100 -> "Age should be between 18 and 100."
    p.ft !in 4..7 || p.inch !in 0..11 -> "Check your height."
    p.wt !in 80.0..700.0 -> "Enter your current weight in pounds."
    p.goal < minGoal(p) -> "For your height, a goal under ${minGoal(p)} lb falls below a healthy BMI. Pick ${minGoal(p)} or higher."
    p.goal >= p.wt -> "Goal weight should be below your current weight."
    p.steps !in 0..40000 || p.water !in 16..200 || p.cup !in 4..40 || p.cup > p.water -> "Check the step, water and cup numbers."
    else -> null
}

fun exerciseKcal(met: Double, kg: Double, minutes: Int): Int = ((met - 1) * kg * minutes / 60).roundToInt()

/* ---------- weight trend ---------- */

data class TrendPoint(val date: String, val lb: Double, val avg: Double)

/** Each weigh-in with the average of the weigh-ins in the 7 days ending on it. */
fun trend(weights: List<Weigh>): List<TrendPoint> {
    val s = weights.sortedBy { it.date }
    return s.map { x ->
        val from = LocalDate.parse(x.date).minusDays(6).toString()
        val win = s.filter { it.date >= from && it.date <= x.date }
        TrendPoint(x.date, x.lb, win.map { it.lb }.average())
    }
}

/** Pounds lost per week, comparing the latest trend point with one 1–5 weeks earlier. */
fun recentRate(t: List<TrendPoint>): Double? {
    val last = t.lastOrNull() ?: return null
    val ld = LocalDate.parse(last.date)
    val ref = t.lastOrNull {
        val d = LocalDate.parse(it.date)
        !d.isAfter(ld.minusDays(7)) && !d.isBefore(ld.minusDays(35))
    } ?: return null
    val days = ChronoUnit.DAYS.between(LocalDate.parse(ref.date), ld)
    return (ref.avg - last.avg) / (days / 7.0)
}

/** Most recent distinct foods, newest first, for one-tap logging. */
fun recentFoods(days: Map<String, Day>, limit: Int = 10): List<Food> {
    val seen = LinkedHashMap<String, Food>()
    for (date in days.keys.sortedDescending()) {
        for (f in days.getValue(date).food.asReversed()) {
            val key = f.name.lowercase()
            if (key !in seen) seen[key] = f
            if (seen.size >= limit) return seen.values.toList()
        }
    }
    return seen.values.toList()
}

fun autoMeal(hour: Int, minute: Int): String {
    val h = hour + minute / 60.0
    return when {
        h < 10.5 -> "Breakfast"
        h < 14.5 -> "Lunch"
        h < 17.0 -> "Snacks"
        h < 21.0 -> "Dinner"
        else -> "Snacks"
    }
}
