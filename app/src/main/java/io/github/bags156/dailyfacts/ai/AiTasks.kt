package io.github.bags156.dailyfacts.ai

import android.content.Context
import io.github.bags156.dailyfacts.data.AppData
import io.github.bags156.dailyfacts.data.Finding
import io.github.bags156.dailyfacts.data.NUTRIENTS
import io.github.bags156.dailyfacts.data.Profile
import io.github.bags156.dailyfacts.data.TargetKind
import io.github.bags156.dailyfacts.data.averageTotals
import io.github.bags156.dailyfacts.data.formatAmount
import io.github.bags156.dailyfacts.data.nutrientTotals
import io.github.bags156.dailyfacts.data.plan
import io.github.bags156.dailyfacts.data.recentRate
import io.github.bags156.dailyfacts.data.targets
import io.github.bags156.dailyfacts.data.trend
import io.github.bags156.dailyfacts.food.FoodParser
import io.github.bags156.dailyfacts.food.LookupItem
import io.github.bags156.dailyfacts.food.ParsedItem
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** The prompts. Numbers always come from the app; the model reads text and words advice. */
object AiTasks {
    private const val COACH_RULES =
        "You are the on-device coach inside Daily Facts, a private weight-loss and nutrition log on the user's phone. " +
            "Be warm, plain and specific. Use only the numbers given to you and never invent numbers. You are not a doctor: " +
            "don't diagnose, don't recommend supplement doses or medication changes, and suggest a doctor for medical " +
            "questions or symptoms. Never suggest eating below the calorie floor, skipping meals, fasting, purging or extreme diets. " +
            "If they ate a lot, stay calm and point to the next meal, a walk or tomorrow."

    /** "chicken burrito bowl and a diet coke" -> foods with amounts. */
    suspend fun parseMeal(context: Context, text: String): List<ParsedItem> {
        val system = "You turn food log entries into a short list of foods for a USDA food database search. Reply with JSON only."
        val user = "Entry: $text\n\n" +
            "Reply with JSON like {\"items\":[{\"food\":\"scrambled eggs\",\"amount\":2,\"unit\":\"large\",\"grams\":100}]}.\n" +
            "Rules: one item per separate food or drink. \"food\" is a short generic name a nutrition database would use, " +
            "keeping the cooking method and chain-restaurant dish names (for example \"Big Mac\"). \"amount\" is how many " +
            "(default 1). \"unit\" is one of cup, tbsp, tsp, oz, g, lb, ml, fl oz, slice, piece, large, medium, small, bowl, " +
            "can, bottle, glass, bar, scoop, serving, or \"\" for a plain count. \"grams\" is your best estimate of the total grams eaten."
        return items(LocalAi.generate(context, system, user, 400))
    }

    /**
     * A restaurant dish's parts with typical portions, from its menu description. The app checks the answer
     * (it has to name parts, not repeat the dish) and falls back to its own reading of the description.
     */
    suspend fun dishParts(context: Context, dish: String, description: String, place: String): List<ParsedItem> {
        val system = "You estimate what is in a restaurant dish so its nutrition can be looked up in a USDA food database. Reply with JSON only."
        val user = "Restaurant: $place\nDish: $dish\nMenu description: ${description.ifBlank { "(none)" }}\n\n" +
            "List each part of the dish as served, with a typical US restaurant portion. Reply with JSON like " +
            "{\"items\":[{\"food\":\"pulled pork\",\"amount\":5,\"unit\":\"oz\"},{\"food\":\"hamburger bun\",\"amount\":1,\"unit\":\"\"}]}.\n" +
            "Rules: include the bun, bread or tortilla a sandwich, burger or taco comes on, even if the menu doesn't say. " +
            "Leave out sides the menu offers as a choice. \"food\" is a short generic name a nutrition database would use " +
            "(\"smoked sausage\", \"barbecue sauce\", \"coleslaw\", \"cheddar cheese\"), never the dish's own name. " +
            "Typical portions: main meat of a sandwich 4 to 6 oz, a second meat 2 oz, a meat on a plate 6 to 8 oz, cheese 1 oz or 1 slice, " +
            "sauce or dressing 2 tbsp, slaw 1/2 cup, a bun 1. \"unit\" is one of oz, cup, tbsp, tsp, slice, piece, large, medium, small, " +
            "or \"\" for a plain count."
        val out = items(LocalAi.generate(context, system, user, 400))
        val name = io.github.bags156.dailyfacts.food.MenuMatch.compact(dish)
        return out.filter { io.github.bags156.dailyfacts.food.MenuMatch.compact(it.query) != name && (it.grams ?: 0.0) <= 1200.0 }
            .map { it.copy(text = it.query.replaceFirstChar { c -> c.titlecase(Locale.US) }) }
    }

    private fun items(answer: String): List<ParsedItem> {
        val arr = json(answer)?.optJSONArray("items") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val food = o.optString("food").trim().take(80)
            if (food.isBlank()) return@mapNotNull null
            val amount = o.optDouble("amount", 1.0).takeIf { it > 0 && it < 100 } ?: 1.0
            val unit = FoodParser.canonicalUnit(o.optString("unit"))
            val grams = FoodParser.gramsFor(amount, unit) ?: o.optDouble("grams", Double.NaN).takeIf { it in 1.0..3000.0 }
            ParsedItem(text = food, query = food, amount = amount, unit = unit, grams = grams)
        }
    }

    /** For each item, which database entry is closest to what was eaten. */
    suspend fun pickMatches(context: Context, items: List<LookupItem>): List<Int>? {
        val system = "You match foods a person ate to entries in a nutrition database. Reply with JSON only."
        val list = items.mapIndexed { i, it ->
            "Food ${i + 1}: ${it.parsed.text}\n" + it.candidates.mapIndexed { j, c -> "  $j) ${c.description}" }.joinToString("\n")
        }.joinToString("\n")
        val user = "$list\n\nFor each food, pick the entry that best matches what was most likely eaten (form, cooking method, " +
            "restaurant or homemade). Prefer plain, typical versions unless the food says otherwise. " +
            "Reply with JSON like {\"picks\":[0,2]}, one number per food, in order."
        val out = json(LocalAi.generate(context, system, user, 120))?.optJSONArray("picks") ?: return null
        return (0 until out.length()).map { out.optInt(it, 0) }
    }

    /** Three suggestions grounded in the week's findings and today's numbers. */
    suspend fun coach(context: Context, data: AppData, findings: List<Finding>): String {
        val user = summary(data) + "\n\nWhat the app found this week:\n" +
            findings.joinToString("\n") { "- [${it.level}] ${it.title}: ${it.detail}" + if (it.ideas.isNotEmpty()) " Ideas: ${it.ideas.joinToString(", ")}." else "" } +
            "\n\nWrite 3 short suggestions for the rest of today and this week, most important first. One per line, each " +
            "starting with \"• \", under 25 words, concrete (name foods, amounts or actions). Plain text, no headings."
        return LocalAi.generate(context, COACH_RULES, user, 220).trim()
    }

    suspend fun ask(context: Context, data: AppData, question: String): String {
        val user = summary(data) + "\n\nQuestion: $question\n\nAnswer in under 110 words, using the numbers above where they help."
        return LocalAi.generate(context, COACH_RULES, user, 256).trim()
    }

    /** A compact picture of the plan, today and the last week, for the model to reason over. */
    fun summary(data: AppData, today: LocalDate = LocalDate.now()): String {
        val p = data.profile ?: Profile()
        val t = trend(data.weights)
        val wt = t.lastOrNull()?.avg ?: p.wt
        val pl = plan(p, wt)
        val tg = targets(p, pl)
        val day = data.day(today.toString())
        val now = nutrientTotals(day.food)
        val week = averageTotals((1..7).map { data.day(today.minusDays(it.toLong()).toString()) })
        fun line(label: String, totals: io.github.bags156.dailyfacts.data.NutrientTotals?): String {
            if (totals == null) return "$label: nothing logged"
            return "$label: " + NUTRIENTS.filter { it.key in setOf("kcal", "pro", "carb", "fat", "fib", "sat", "na", "k", "ca", "fe", "vD", "mg") }
                .joinToString(", ") { n ->
                    val v = totals[n.key]
                    val target = tg[n.key]
                    val pct = target?.let { " (${(v / it.amount * 100).roundToInt()}% of ${if (it.kind == TargetKind.AtMost) "limit" else "target"})" }.orEmpty()
                    "${n.name.lowercase()} ${formatAmount(v, n.unit)}$pct"
                }
        }
        val rate = recentRate(t)
        val f = { n: Int -> String.format(Locale.US, "%,d", n) }
        return "Person: ${if (p.sex == "f") "woman" else "man"}, ${p.age}, desk job, mostly sedentary. Trend weight " +
            String.format(Locale.US, "%.1f", wt) + " lb, goal ${p.goal.roundToInt()} lb" +
            (rate?.let { String.format(Locale.US, ", losing %.1f lb a week lately", it) } ?: "") + ".\n" +
            "Plan: ${f(pl.budget)} calories a day (floor ${f(pl.floor)}), protein ${pl.proteinG} g, water ${p.water} oz, steps ${f(p.steps)}.\n" +
            "Now: ${today.format(DateTimeFormatter.ofPattern("EEEE", Locale.US))} ${LocalTime.now().format(DateTimeFormatter.ofPattern("h:mm a", Locale.US))}. " +
            "Exercise logged today ${f(day.burned)} cal, water ${day.waterTotal} oz, steps ${f(day.steps)}" +
            (if (day.sleepMin > 0) String.format(Locale.US, ", slept %.1f h", day.sleepMin / 60.0) else "") + ".\n" +
            "Foods today: " + day.food.joinToString("; ") { "${it.meal}: ${it.name}${it.portion?.let { p2 -> " ($p2)" }.orEmpty()} ${it.kcal} cal" }.ifBlank { "none yet" } + "\n" +
            line("Today so far", if (day.food.isEmpty()) null else now) + "\n" +
            line("Average of the last 7 logged days", week)
    }

    private fun json(text: String): JSONObject? {
        val a = text.indexOf('{')
        val b = text.lastIndexOf('}')
        if (a < 0 || b <= a) return null
        return runCatching { JSONObject(text.substring(a, b + 1)) }.getOrNull()
    }

    @Suppress("unused")
    private fun jsonArray(text: String): JSONArray? = runCatching { JSONArray(text) }.getOrNull()
}
