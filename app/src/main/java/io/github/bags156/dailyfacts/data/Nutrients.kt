package io.github.bags156.dailyfacts.data

import kotlin.math.roundToInt

enum class NutrientGroup { Macro, Vitamin, Mineral }

/** How a target reads: reach at least this much, or stay under it. */
enum class TargetKind { AtLeast, AtMost, Info }

data class Nutrient(val key: String, val name: String, val unit: String, val group: NutrientGroup)

/**
 * Same keys, same order as the columns of assets/foods.tsv.gz (scripts/build_foods.py).
 * All values are per logged portion in the app, per 100 g in the asset.
 */
val NUTRIENTS = listOf(
    Nutrient("kcal", "Calories", "kcal", NutrientGroup.Macro),
    Nutrient("pro", "Protein", "g", NutrientGroup.Macro),
    Nutrient("carb", "Total carbohydrate", "g", NutrientGroup.Macro),
    Nutrient("fat", "Total fat", "g", NutrientGroup.Macro),
    Nutrient("fib", "Dietary fiber", "g", NutrientGroup.Macro),
    Nutrient("sug", "Total sugars", "g", NutrientGroup.Macro),
    Nutrient("sat", "Saturated fat", "g", NutrientGroup.Macro),
    Nutrient("chol", "Cholesterol", "mg", NutrientGroup.Macro),
    Nutrient("na", "Sodium", "mg", NutrientGroup.Mineral),
    Nutrient("k", "Potassium", "mg", NutrientGroup.Mineral),
    Nutrient("ca", "Calcium", "mg", NutrientGroup.Mineral),
    Nutrient("fe", "Iron", "mg", NutrientGroup.Mineral),
    Nutrient("mg", "Magnesium", "mg", NutrientGroup.Mineral),
    Nutrient("zn", "Zinc", "mg", NutrientGroup.Mineral),
    Nutrient("vA", "Vitamin A", "µg", NutrientGroup.Vitamin),
    Nutrient("vC", "Vitamin C", "mg", NutrientGroup.Vitamin),
    Nutrient("vD", "Vitamin D", "µg", NutrientGroup.Vitamin),
    Nutrient("vE", "Vitamin E", "mg", NutrientGroup.Vitamin),
    Nutrient("vK", "Vitamin K", "µg", NutrientGroup.Vitamin),
    Nutrient("b6", "Vitamin B6", "mg", NutrientGroup.Vitamin),
    Nutrient("b12", "Vitamin B12", "µg", NutrientGroup.Vitamin),
    Nutrient("fol", "Folate", "µg", NutrientGroup.Vitamin),
)

val NUTRIENT_BY_KEY: Map<String, Nutrient> = NUTRIENTS.associateBy { it.key }

data class Target(val amount: Double, val kind: TargetKind)

/**
 * Daily targets. Calories and protein come from the plan; fat, carbs and saturated fat are
 * shares of the calorie budget (Dietary Guidelines ranges); fiber, vitamins and minerals are the
 * National Academies' RDAs / AIs for adults by sex and age; sodium is the 2,300 mg limit.
 */
fun targets(p: Profile, pl: Plan): Map<String, Target> {
    val male = p.sex != "f"
    val age = p.age
    val kcal = pl.budget.toDouble()
    fun least(v: Double) = Target(v, TargetKind.AtLeast)
    fun most(v: Double) = Target(v, TargetKind.AtMost)
    return mapOf(
        "kcal" to most(kcal),
        "pro" to least(pl.proteinG.toDouble()),
        "carb" to Target((kcal * 0.45 / 4).roundToInt().toDouble(), TargetKind.Info),
        "fat" to Target((kcal * 0.30 / 9).roundToInt().toDouble(), TargetKind.Info),
        "fib" to least(if (male) (if (age <= 50) 38.0 else 30.0) else (if (age <= 50) 25.0 else 21.0)),
        "sat" to most((kcal * 0.10 / 9).roundToInt().toDouble()),
        "na" to most(2300.0),
        "k" to least(if (male) 3400.0 else 2600.0),
        "ca" to least(if (male) (if (age <= 70) 1000.0 else 1200.0) else (if (age <= 50) 1000.0 else 1200.0)),
        "fe" to least(if (male || age > 50) 8.0 else 18.0),
        "mg" to least(if (male) (if (age <= 30) 400.0 else 420.0) else (if (age <= 30) 310.0 else 320.0)),
        "zn" to least(if (male) 11.0 else 8.0),
        "vA" to least(if (male) 900.0 else 700.0),
        "vC" to least(if (male) 90.0 else 75.0),
        "vD" to least(if (age <= 70) 15.0 else 20.0),
        "vE" to least(15.0),
        "vK" to least(if (male) 120.0 else 90.0),
        "b6" to least(if (age <= 50) 1.3 else if (male) 1.7 else 1.5),
        "b12" to least(2.4),
        "fol" to least(400.0),
    )
}

/** Totals for a set of foods, plus how much of the calories came from foods with nutrient data. */
data class NutrientTotals(val amounts: Map<String, Double>, val kcalWithData: Int, val kcalTotal: Int) {
    /** Share of calories that carry full nutrient data (1.0 when everything came from the database). */
    val coverage: Double get() = if (kcalTotal <= 0) 0.0 else kcalWithData.toDouble() / kcalTotal

    operator fun get(key: String): Double = amounts[key] ?: 0.0
}

fun nutrientTotals(foods: List<Food>): NutrientTotals {
    val sums = HashMap<String, Double>()
    var withData = 0
    for (f in foods) {
        if (f.nutrients.isEmpty()) {
            // Typed in by hand: only calories and protein are known.
            sums["kcal"] = (sums["kcal"] ?: 0.0) + f.kcal
            sums["pro"] = (sums["pro"] ?: 0.0) + f.protein
            continue
        }
        withData += f.kcal
        for ((k, v) in f.nutrients) sums[k] = (sums[k] ?: 0.0) + v
        // kcal and protein on the entry are what the label shows; keep them authoritative.
        sums["kcal"] = (sums["kcal"] ?: 0.0) - (f.nutrients["kcal"] ?: 0.0) + f.kcal
        sums["pro"] = (sums["pro"] ?: 0.0) - (f.nutrients["pro"] ?: 0.0) + f.protein
    }
    return NutrientTotals(sums, withData, foods.sumOf { it.kcal })
}

/** Average of each nutrient over days, counting only days that have food logged. */
fun averageTotals(days: List<Day>): NutrientTotals? {
    val logged = days.filter { it.food.isNotEmpty() }
    if (logged.isEmpty()) return null
    val per = logged.map { nutrientTotals(it.food) }
    val keys = per.flatMap { it.amounts.keys }.toSet()
    val avg = keys.associateWith { k -> per.sumOf { it[k] } / logged.size }
    return NutrientTotals(avg, per.sumOf { it.kcalWithData } / logged.size, per.sumOf { it.kcalTotal } / logged.size)
}

fun percentOf(amount: Double, target: Target?): Int? =
    if (target == null || target.amount <= 0) null else (amount / target.amount * 100).roundToInt()

/** Short, readable amount with its unit: "1,234 mg", "3.4 µg", "12 g". */
fun formatAmount(v: Double, unit: String): String {
    val n = when {
        v >= 100 -> String.format(java.util.Locale.US, "%,d", v.roundToInt())
        v >= 10 -> String.format(java.util.Locale.US, "%.0f", v)
        v >= 1 -> String.format(java.util.Locale.US, "%.1f", v).removeSuffix(".0")
        v > 0 -> String.format(java.util.Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
        else -> "0"
    }
    return "$n $unit"
}
