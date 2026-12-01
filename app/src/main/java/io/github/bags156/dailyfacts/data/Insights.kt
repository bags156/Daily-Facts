package io.github.bags156.dailyfacts.data

import java.time.LocalDate
import kotlin.math.roundToInt

enum class Level { Act, Watch, Good }

/** One observation from the last week, written plainly, with foods that would help. */
data class Finding(
    val key: String,
    val level: Level,
    val title: String,
    val detail: String,
    val ideas: List<String> = emptyList(),
)

/** Where each nutrient is easy to get. Common foods, US portions. */
val FOOD_IDEAS: Map<String, List<String>> = mapOf(
    "pro" to listOf("Greek yogurt (17 g per cup)", "chicken breast (26 g per 3 oz)", "cottage cheese", "eggs", "tuna", "lentils"),
    "fib" to listOf("lentils or black beans (15 g per cup)", "raspberries (8 g per cup)", "oatmeal", "chia seeds", "broccoli", "whole-wheat bread"),
    "k" to listOf("baked potato with skin", "white beans", "banana", "plain yogurt", "spinach", "avocado"),
    "ca" to listOf("plain yogurt", "milk or fortified soy milk", "cheese", "calcium-set tofu", "sardines"),
    "mg" to listOf("pumpkin seeds", "almonds", "spinach", "black beans", "edamame", "dark chocolate"),
    "vD" to listOf("salmon or trout", "fortified milk", "eggs", "UV-exposed mushrooms"),
    "vC" to listOf("bell peppers", "oranges", "strawberries", "broccoli", "kiwi"),
    "vA" to listOf("sweet potato", "carrots", "spinach", "cantaloupe"),
    "vE" to listOf("almonds", "sunflower seeds", "peanut butter", "avocado"),
    "vK" to listOf("spinach", "kale", "broccoli", "Brussels sprouts"),
    "b6" to listOf("chickpeas", "salmon", "chicken", "potatoes", "bananas"),
    "b12" to listOf("salmon or tuna", "milk and yogurt", "eggs", "lean beef"),
    "fol" to listOf("lentils", "spinach", "asparagus", "fortified cereal", "black-eyed peas"),
    "fe" to listOf("lean beef", "lentils", "spinach", "fortified cereal", "pumpkin seeds"),
    "zn" to listOf("lean beef", "pumpkin seeds", "chickpeas", "cashews", "oysters"),
)

private fun n(v: Number): String = String.format(java.util.Locale.US, "%,d", v.toLong())

private val MICRO_KEYS = listOf("fib", "k", "ca", "mg", "vD", "vC", "vA", "vE", "vK", "b6", "b12", "fol", "fe", "zn")

/**
 * Plain rules over the last week of logging, against the plan and standard daily targets. The
 * on-device AI only rewrites these in friendlier words; the substance always comes from here.
 *
 * Uses the 7 days before [today]; if none of them has food logged, uses [today] so far.
 */
fun insights(data: AppData, today: LocalDate = LocalDate.now()): List<Finding> {
    val p = data.profile ?: return emptyList()
    val t = trend(data.weights)
    val pl = plan(p, t.lastOrNull()?.avg ?: p.wt)
    val tg = targets(p, pl)
    val out = mutableListOf<Finding>()

    var window = (1..7).map { data.day(today.minusDays(it.toLong()).toString()) }
    var label = "the last 7 days"
    if (window.none { it.food.isNotEmpty() }) {
        window = listOf(data.day(today.toString()))
        label = "today so far"
    }
    val logged = window.filter { it.food.isNotEmpty() }
    val avg = averageTotals(window)

    if (logged.isEmpty()) {
        return listOf(Finding("start", Level.Watch, "Log a few days to get suggestions", "Suggestions look at a week of meals, water and steps against your plan."))
    }
    if (label != "today so far" && logged.size < 4) {
        out += Finding(
            "logging", Level.Watch, "Log more days for clearer patterns",
            "${logged.size} of the last 7 days have food logged. Averages get reliable at 4 or more.",
        )
    }

    if (avg != null) {
        val eaten = avg["kcal"]
        val fullDay = label != "today so far"
        // Calories
        if (fullDay) {
            when {
                eaten < pl.floor - 100 -> out += Finding(
                    "kcal-low", Level.Act, "Eating well under your budget",
                    "You averaged ${n(eaten.roundToInt())} calories on logged days, under the ${n(pl.floor)} floor. Eating this little tends to cost muscle and stall loss. Aim closer to ${n(pl.budget)}.",
                    FOOD_IDEAS.getValue("pro").take(3),
                )
                eaten > pl.budget + 250 -> out += Finding(
                    "kcal-high", Level.Watch, "Running over budget",
                    "You averaged ${n(eaten.roundToInt())} calories against a ${n(pl.budget)} budget, about ${n((eaten - pl.budget).roundToInt())} over a day." +
                        topSources(logged, "kcal")?.let { " Biggest contributors: $it." }.orEmpty(),
                )
                else -> out += Finding("kcal-ok", Level.Good, "Calories on plan", "You averaged ${n(eaten.roundToInt())} against a ${n(pl.budget)} budget.")
            }
        }
        // Protein
        val pro = avg["pro"]
        val proTarget = tg.getValue("pro").amount
        if (pro < proTarget * 0.8) {
            out += Finding(
                "pro", Level.Act, "Protein is low",
                "${pro.roundToInt()} g a day against ${proTarget.roundToInt()} g. Protein keeps you full and protects muscle while you lose fat.",
                FOOD_IDEAS.getValue("pro"),
            )
        } else if (fullDay) {
            out += Finding("pro-ok", Level.Good, "Protein on target", "${pro.roundToInt()} g a day.")
        }

        if (avg.coverage >= 0.6) {
            // Fiber
            val fib = avg["fib"]
            val fibTarget = tg.getValue("fib").amount
            if (fib < fibTarget * 0.7) {
                out += Finding(
                    "fib", Level.Act, "Fiber is low",
                    "${fib.roundToInt()} g a day against ${fibTarget.roundToInt()} g. Fiber helps fullness, digestion and cholesterol.",
                    FOOD_IDEAS.getValue("fib"),
                )
            }
            // Sodium
            val na = avg["na"]
            if (na > 2300) {
                out += Finding(
                    "na", if (na > 3200) Level.Act else Level.Watch, "Sodium is high",
                    "${String.format(java.util.Locale.US, "%,d", na.roundToInt())} mg a day against a 2,300 mg limit." +
                        topSources(logged, "na")?.let { " Most came from $it." }.orEmpty(),
                    listOf("cook at home a few more meals", "rinse canned beans", "pick low-sodium soups and sauces"),
                )
            }
            // Saturated fat
            val sat = avg["sat"]
            val satPct = if (eaten > 0) sat * 9 / eaten * 100 else 0.0
            if (satPct > 10.5) {
                out += Finding(
                    "sat", Level.Watch, "Saturated fat is high",
                    "${satPct.roundToInt()}% of calories against a 10% limit." +
                        topSources(logged, "sat")?.let { " Top sources: $it." }.orEmpty(),
                    listOf("olive oil instead of butter", "chicken, fish or beans in place of red meat a few times a week", "lower-fat dairy"),
                )
            }
            // Vitamins and minerals
            val low = MICRO_KEYS.filter { it != "fib" }.mapNotNull { k ->
                val target = tg[k] ?: return@mapNotNull null
                val pct = avg[k] / target.amount
                if (pct < 0.7) k to pct else null
            }.sortedBy { it.second }
            if (low.isNotEmpty()) {
                val names = low.take(5).joinToString(", ") { (k, pct) -> "${NUTRIENT_BY_KEY.getValue(k).name} ${(pct * 100).roundToInt()}%" }
                val ideas = low.take(3).flatMap { (k, _) -> FOOD_IDEAS[k].orEmpty().take(2) }.distinct()
                val dNote = if (low.any { it.first == "vD" }) " Vitamin D is hard to get from food alone; ask your doctor whether to check your level." else ""
                out += Finding(
                    "micro", Level.Watch, "Running low on some vitamins and minerals",
                    "Average of your daily target over $label: $names.$dNote",
                    ideas,
                )
            } else if (fullDay) {
                out += Finding("micro-ok", Level.Good, "Vitamins and minerals look covered", "Every tracked vitamin and mineral averaged at least 70% of its target.")
            }
        } else if (fullDay) {
            out += Finding(
                "coverage", Level.Watch, "Look up foods to see vitamins",
                "Most calories were typed in by hand, so fiber, vitamins and minerals can't be judged. Foods you look up carry their full nutrients.",
            )
        }
    }

    // Water and steps
    val waterDays = window.filter { it.waterTotal > 0 }
    if (waterDays.isNotEmpty()) {
        val w = waterDays.sumOf { it.waterTotal } / waterDays.size
        if (w < p.water * 0.75) {
            out += Finding("water", Level.Watch, "Drinking less than your goal", "$w oz a day against ${p.water} oz. Keep a bottle where you work.")
        }
    }
    val stepDays = window.filter { it.steps > 0 }
    if (stepDays.isNotEmpty()) {
        val s = stepDays.sumOf { it.steps } / stepDays.size
        if (s < p.steps * 0.8) {
            out += Finding(
                "steps", Level.Act, "Steps are under goal",
                "${String.format(java.util.Locale.US, "%,d", s)} a day against ${String.format(java.util.Locale.US, "%,d", p.steps)}. For a desk job, a 10-minute walk after lunch and after dinner adds about 2,000.",
            )
        } else if (label != "today so far") {
            out += Finding("steps-ok", Level.Good, "Steps on goal", "${String.format(java.util.Locale.US, "%,d", s)} a day.")
        }
    }

    // Sleep (from Health Connect when connected)
    val sleepDays = window.filter { it.sleepMin > 0 }
    if (sleepDays.size >= 3) {
        val h = sleepDays.sumOf { it.sleepMin } / sleepDays.size / 60.0
        if (h < 7) {
            out += Finding(
                "sleep", Level.Watch, "Sleep is short",
                String.format(java.util.Locale.US, "%.1f hours a night. ", h) + "Short sleep raises hunger the next day. Aim for 7 or more: a set bedtime and no screens for the last half hour help.",
            )
        }
    }

    // Weight trend
    val rate = recentRate(t)
    if (rate != null && t.size >= 4) {
        when {
            rate > 2.0 -> out += Finding(
                "fast", Level.Watch, "Losing faster than planned",
                String.format(java.util.Locale.US, "About %.1f lb a week lately. ", rate) + "Fine in the first weeks; after that, faster than 2 lb a week can cost muscle. Make sure you're eating close to your budget with enough protein.",
            )
            rate < 0.2 && LocalDate.parse(t.first().date).isBefore(today.minusDays(21)) -> out += Finding(
                "flat", Level.Watch, "Weight has leveled off",
                "Plateaus are normal. If it lasts another week or two, weigh portions for a few days: calories are often undercounted.",
            )
            else -> {}
        }
    }

    return out.sortedBy { it.level.ordinal }
}

/** The 2–3 foods that contributed most of a nutrient over the logged days. */
private fun topSources(days: List<Day>, key: String): String? {
    val byName = HashMap<String, Double>()
    for (d in days) for (f in d.food) {
        val v = if (key == "kcal") f.kcal.toDouble() else f.nutrients[key] ?: continue
        val name = f.name.substringBefore(',').lowercase().trim()
        byName[name] = (byName[name] ?: 0.0) + v
    }
    val top = byName.entries.sortedByDescending { it.value }.take(3).map { it.key }
    return if (top.isEmpty()) null else top.joinToString(", ")
}
