package io.github.bags156.dailyfacts.food

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** One food from what you typed: "2 large eggs" -> query "eggs", amount 2, unit "large". */
data class ParsedItem(
    val text: String,
    val query: String,
    val amount: Double? = null,
    val unit: String? = null,
    /** Grams when you gave a weight, or the on-device AI's estimate. */
    val grams: Double? = null,
)

data class Resolved(val grams: Double, val label: String)

/** The plain-text parser used when on-device AI is off or unavailable, and to read the AI's units. */
object FoodParser {
    private val WORD_NUMBERS = mapOf(
        "a" to 1.0, "an" to 1.0, "one" to 1.0, "two" to 2.0, "three" to 3.0, "four" to 4.0, "five" to 5.0,
        "six" to 6.0, "seven" to 7.0, "eight" to 8.0, "nine" to 9.0, "ten" to 10.0, "twelve" to 12.0,
        "half" to 0.5, "couple" to 2.0, "few" to 3.0, "dozen" to 12.0,
    )

    /** Spoken unit -> canonical unit. */
    private val UNITS = linkedMapOf(
        "fl oz" to "fl oz", "fluid ounce" to "fl oz", "fluid ounces" to "fl oz",
        "cups" to "cup", "cup" to "cup", "c" to "cup",
        "tablespoons" to "tbsp", "tablespoon" to "tbsp", "tbsp" to "tbsp", "tbs" to "tbsp", "tbsps" to "tbsp",
        "teaspoons" to "tsp", "teaspoon" to "tsp", "tsp" to "tsp", "tsps" to "tsp",
        "ounces" to "oz", "ounce" to "oz", "oz" to "oz",
        "pounds" to "lb", "pound" to "lb", "lbs" to "lb", "lb" to "lb",
        "grams" to "g", "gram" to "g", "g" to "g", "kg" to "kg", "ml" to "ml", "l" to "l", "liter" to "l", "litre" to "l",
        "slices" to "slice", "slice" to "slice", "pieces" to "piece", "piece" to "piece", "pcs" to "piece", "pc" to "piece",
        "large" to "large", "medium" to "medium", "small" to "small", "extra large" to "extra large", "jumbo" to "extra large",
        "bowls" to "bowl", "bowl" to "bowl", "cans" to "can", "can" to "can", "bottles" to "bottle", "bottle" to "bottle",
        "bars" to "bar", "bar" to "bar", "servings" to "serving", "serving" to "serving", "scoops" to "scoop", "scoop" to "scoop",
        "handfuls" to "handful", "handful" to "handful", "glasses" to "glass", "glass" to "glass", "mugs" to "mug", "mug" to "mug",
        "sticks" to "stick", "stick" to "stick", "packets" to "packet", "packet" to "packet", "plates" to "plate", "plate" to "plate",
    )

    /** Rough grams for a unit when the food's own portions don't include it. */
    private val FALLBACK_GRAMS = mapOf(
        "cup" to 240.0, "tbsp" to 15.0, "tsp" to 5.0, "glass" to 240.0, "mug" to 240.0, "bowl" to 300.0, "plate" to 400.0,
        "handful" to 30.0, "scoop" to 30.0, "slice" to 30.0, "piece" to 50.0, "serving" to 150.0, "can" to 355.0,
        "bottle" to 500.0, "bar" to 50.0, "stick" to 10.0, "packet" to 10.0, "fl oz" to 29.6,
    )

    private val WEIGHTS = mapOf("g" to 1.0, "kg" to 1000.0, "oz" to 28.35, "lb" to 453.6, "ml" to 1.0, "l" to 1000.0, "fl oz" to 29.6)

    /** Drinks that come in a can, so a plain count means cans. */
    private val CANNED = Regex("""\b(lacroix|la croix|bubly|spindrift|waterloo|polar seltzer)\b""", RegexOption.IGNORE_CASE)

    /** Dishes whose names contain "and"; never split there. */
    private val COMPOUNDS = listOf(
        "mac and cheese", "macaroni and cheese", "peanut butter and jelly", "rice and beans", "beans and rice", "fish and chips",
        "ham and cheese", "chips and salsa", "half and half", "biscuits and gravy", "sausage and peppers", "spinach and artichoke",
        "salt and vinegar", "sweet and sour", "bread and butter", "cookies and cream", "franks and beans", "pork and beans",
        "lox and bagel", "egg and cheese", "bacon and egg", "steak and eggs", "shrimp and grits", "chicken and waffles",
        "chicken and rice", "chicken and dumplings", "meat and cheese", "cheese and crackers",
    )

    /** "cups" -> "cup", "Tablespoon" -> "tbsp"; null for words that aren't units. */
    fun canonicalUnit(u: String?): String? {
        val k = u?.lowercase(Locale.US)?.trim()?.trimEnd('.') ?: return null
        if (k.isEmpty()) return null
        return UNITS[k] ?: k.takeIf { it in UNITS.values }
    }

    /** Grams for a weight unit, or null for household units. */
    fun gramsFor(amount: Double, unit: String?): Double? = unit?.let { WEIGHTS[it] }?.let { it * amount }

    fun parse(text: String): List<ParsedItem> {
        var t = " " + text.lowercase(Locale.US).replace('\n', ',').replace(";", ",").replace(" + ", ",").replace(" & ", " and ") + " "
        val protected = COMPOUNDS.filter { it in t }
        protected.forEachIndexed { i, c -> t = t.replace(c, "\u0001$i\u0001") }
        val parts = t.split(",", " and ", " plus ", " then ").map { it.trim() }.filter { it.isNotBlank() }
        return parts.mapNotNull { raw ->
            var p = raw
            protected.forEachIndexed { i, c -> p = p.replace("\u0001$i\u0001", c) }
            parseOne(p)
        }
    }

    /** Espresso drinks the database doesn't list, as espresso and milk in fluid ounces per drink. */
    private val RECIPES = mapOf(
        "cortado" to (2.0 to 2.0), "gibraltar" to (2.0 to 2.0), "flat white" to (2.0 to 4.0), "piccolo" to (1.0 to 3.0),
    )
    private val MILKS = mapOf(
        "oat" to "oat milk", "almond" to "almond milk", "soy" to "soy milk", "coconut" to "coconut milk beverage",
        "skim" to "skim milk", "nonfat" to "skim milk", "fat-free" to "skim milk", "2%" to "reduced fat milk", "1%" to "low fat milk",
        "whole" to "whole milk",
    )
    private val COUNT_WORDS = mapOf("a" to 1.0, "an" to 1.0, "one" to 1.0, "two" to 2.0, "three" to 3.0)
    private val RECIPE = Regex(
        """(?:\b(\d+(?:\.\d+)?|a|an|one|two|three)\s+)?(?:\b(oat|almond|soy|coconut|skim|nonfat|fat-free|2%|1%|whole)\s+(?:milk\s+)?)?\b(cortado|gibraltar|flat white|piccolo)(?:e?s)?\b""" +
            """(?:\s+(?:with|w/)\s+(oat|almond|soy|coconut|skim|nonfat|fat-free|2%|1%|whole)\s+milk)?""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Takes espresso drinks the database doesn't have out of the text, as their parts: "cortado" -> 2 fl oz espresso
     * and 2 fl oz whole milk ("oat milk cortado" uses oat milk). Returns what's left to read, and those parts.
     */
    fun drinkRecipes(text: String): Pair<String, List<ParsedItem>> {
        val parts = ArrayList<ParsedItem>()
        val rest = RECIPE.replace(text) { m ->
            val n = m.groupValues[1].lowercase().let { COUNT_WORDS[it] ?: it.toDoubleOrNull() } ?: 1.0
            val drink = m.groupValues[3].lowercase()
            val (espresso, milk) = RECIPES[drink] ?: return@replace m.value
            val milkKind = MILKS[(m.groupValues[2].ifEmpty { m.groupValues[4] }).lowercase()] ?: "whole milk"
            parts += ParsedItem(drink, "espresso", espresso * n, "fl oz", gramsFor(espresso * n, "fl oz"))
            parts += ParsedItem(drink, milkKind, milk * n, "fl oz", gramsFor(milk * n, "fl oz"))
            " "
        }
        // Joining words left behind: "cortado and a croissant" -> "a croissant".
        val cleaned = rest.replace(Regex("""^[\s,;]*(?:and|&|with|plus)?\s*|\s*(?:and|&|with|plus)?[\s,;]*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+(?:and|&)\s+(?:and|&)\s+""", RegexOption.IGNORE_CASE), " and ").trim()
        return cleaned to parts
    }

    /** Egg styles to the cooking word the database uses: "eggs over easy" -> "eggs fried". */
    fun normalizeCooking(s: String): String =
        s.replace(Regex("""\bover[- ](easy|medium|hard|well)\b|\bsunny[- ]side[- ]up\b""", RegexOption.IGNORE_CASE), "fried")

    /** How food is cooked or prepared, which changes its numbers ("fried egg" vs "egg"). */
    private val METHODS = setOf(
        "fried", "deep-fried", "pan-fried", "air-fried", "stir-fried", "grilled", "baked", "boiled", "hard-boiled", "soft-boiled",
        "poached", "scrambled", "roasted", "smoked", "steamed", "raw", "sauteed", "sautéed", "breaded", "battered", "broiled",
        "blackened", "barbecued", "bbq", "toasted", "rotisserie", "crispy", "braised", "stewed", "mashed", "creamed", "candied",
        "pickled", "canned", "frozen", "dried", "buttered", "glazed", "microwaved",
    )

    /**
     * Puts back a cooking word the on-device AI dropped: you typed "1 fried egg", it answered "egg", and plain "egg"
     * matches any egg. Looks at the few words before the food's name in what you typed.
     */
    fun keepCooking(item: ParsedItem, typed: String): ParsedItem {
        val query = normalizeDish(item.query)
        val head = FoodDb.tokens(query).lastOrNull() ?: return item.copy(query = query)
        // Only the words of this food's own part of the sentence: "grilled chicken and rice" gives rice nothing.
        val parts = normalizeCooking(typed).lowercase()
            .split(Regex(""",|;|\band\b|\bwith\b|\bplus\b|\d+(?:[./]\d+)?"""))
            .map { part -> part.split(Regex("""[^a-zé'-]+""")).filter { it.isNotBlank() } }
        val words = parts.firstOrNull { p -> p.any { FoodDb.stem(it) == head } } ?: return item.copy(query = query)
        val have = query.lowercase().split(Regex("""[^a-zé'-]+""")).toSet()
        val add = words.filter { it in METHODS && it !in have }.distinct()
        if (add.isEmpty()) return item.copy(query = query)
        val prefix = add.joinToString(" ")
        return item.copy(query = "$prefix $query", text = if (add.all { it in item.text.lowercase() }) item.text else "$prefix ${item.text}")
    }

    /** A plain green salad, as USDA names it ("salad" alone would match salad dressing or coleslaw). */
    private val GREEN_SALAD = Regex("""^(?:(?:a|an|one|1|small|large|big|my)\s+)*(?:side|green|garden|house|tossed|mixed green|mixed|dinner|simple|lettuce)?\s*salads?$""", RegexOption.IGNORE_CASE)

    fun normalizeDish(s: String): String {
        val t = normalizeCooking(s).trim()
        val m = Regex("""^((?:\d+(?:[./]\d+)?|a|an|one)\s+(?:(?:bowls?|cups?|plates?|servings?)\s+(?:of\s+)?)?)?(.*)$""", RegexOption.IGNORE_CASE).find(t) ?: return t
        val (lead, rest) = m.groupValues[1] to m.groupValues[2]
        return if (GREEN_SALAD.matches(rest.trim())) "${lead}lettuce salad with assorted vegetables including tomatoes" else t
    }

    fun parseOne(piece: String): ParsedItem? {
        var s = normalizeDish(piece.trim().removePrefix("had ").removePrefix("ate ").removePrefix("some ").trim())
        if (s.isBlank()) return null
        var amount: Double? = null
        var unit: String? = null

        // A weight anywhere: "chicken breast 6 oz", "150g rice"
        Regex("""(\d+(?:\.\d+)?)\s*(fl oz|oz|ounces?|g|grams?|kg|lbs?|pounds?|ml)\b""").find(s)?.let { m ->
            amount = m.groupValues[1].toDouble()
            unit = UNITS[m.groupValues[2]] ?: m.groupValues[2]
            s = s.removeRange(m.range).trim()
        }
        if (amount == null) {
            leadingAmount(s)?.let { a ->
                amount = a
                s = s.replace(Regex("""^(\d+/\d+|\d+(?:\.\d+)?(\s+\d+/\d+)?|[½¼¾⅓])\s*"""), "")
            } ?: run {
                val first = s.substringBefore(' ')
                WORD_NUMBERS[first]?.let { a ->
                    amount = a
                    s = s.substringAfter(' ', "").removePrefix("of ").removePrefix("a ").trim()
                    if (first == "half" && s.startsWith("a ")) s = s.removePrefix("a ")
                }
            }
            if (unit == null) {
                for ((spoken, canon) in UNITS) {
                    if (s == spoken || s.startsWith("$spoken ")) {
                        unit = canon
                        s = s.removePrefix(spoken).trim().removePrefix("of ").trim()
                        break
                    }
                }
            }
        }
        val query = s.replace(Regex("""\s+"""), " ").trim().trim(',', '.')
        if (query.isBlank()) return null
        // "a lime LaCroix" is a 12 oz can.
        if (unit == null && CANNED.containsMatchIn(query)) unit = "can"
        val grams = unit?.let { u -> WEIGHTS[u]?.let { w -> (amount ?: 1.0) * w } }
        return ParsedItem(piece.trim(), query, amount, unit, grams)
    }

    /**
     * Grams for an amount of a food: an explicit weight wins, then the food's own household portion for
     * the unit, then a countable portion for a plain count, then the database's typical serving.
     */
    fun resolve(food: DbFood, item: ParsedItem): Resolved {
        val amount = item.amount ?: 1.0
        val unit = item.unit
        if (unit != null && WEIGHTS.containsKey(unit) && item.grams != null) {
            return Resolved(item.grams, "${num(amount)} $unit")
        }
        if (unit != null) {
            val p = food.portions.firstOrNull { portionHasUnit(it.label, unit) }
                ?: ALIASES[unit]?.let { alias -> food.portions.firstOrNull { portionHasUnit(it.label, alias) } }
            if (p != null) return Resolved(p.grams / p.count * amount, "${num(amount)} ${plural(unitLabel(p.label, unit), amount)}")
            item.grams?.let { return Resolved(it, "${num(amount)} ${plural(unit, amount)}") }
            FALLBACK_GRAMS[unit]?.let { return Resolved(it * amount, "${num(amount)} ${plural(unit, amount)}") }
            SIZES[unit]?.let { factor ->
                val typical = food.portions.firstOrNull { it.label.lowercase().startsWith("quantity not specified") }
                    ?: food.portions.firstOrNull { isCountable(it.label) }
                if (typical != null) {
                    val per = if (typical.label.lowercase().startsWith("quantity")) typical.grams else typical.grams / typical.count
                    return Resolved(per * factor * amount, "${num(amount)} $unit")
                }
            }
        }
        val countable = food.portions.filter { isCountable(it.label) }
        if (item.amount != null && countable.isNotEmpty()) {
            val p = countable.firstOrNull { "medium" in it.label.lowercase() }
                ?: countable.firstOrNull { c -> SIZE_WORDS.none { it in c.label.lowercase() } }
                ?: countable.first()
            return Resolved(p.grams / p.count * amount, countLabel(p, amount))
        }
        item.grams?.let { return Resolved(it, "${it.roundToInt()} g") }
        val qns = food.portions.firstOrNull { it.label.lowercase().startsWith("quantity not specified") }
        if (qns != null) return Resolved(qns.grams * amount, if (amount == 1.0) "1 serving" else "${num(amount)} servings")
        val typical = countable.firstOrNull { c -> SIZE_WORDS.none { it in c.label.lowercase() } }
            ?: countable.firstOrNull() ?: food.portions.firstOrNull()
        if (typical != null) return Resolved(typical.grams / typical.count * amount, countLabel(typical, amount))
        return Resolved(100.0 * amount, "${(100 * amount).roundToInt()} g")
    }

    /** "1 medium" eaten twice -> "2 medium"; "1 cup, chopped" x 1.5 -> "1.5 cup, chopped". */
    private fun countLabel(p: Portion, amount: Double): String {
        val rest = p.label.lowercase().replaceFirst(Regex("""^(\d+/\d+|\d+(?:\.\d+)?(\s+\d+/\d+)?)\s*"""), "").trim()
        val r = rest.ifBlank { "serving" }
        val plural = amount != 1.0 && Regex("""^[a-z]+$""").matches(r) && r !in SIZES && !r.endsWith("s")
        return "${num(amount)} ${if (plural) r + "s" else r}"
    }

    /** A slice of pizza is a "piece" in the database. */
    private val ALIASES = mapOf("slice" to "piece", "piece" to "slice", "glass" to "cup", "mug" to "cup", "bowl" to "cup")

    /** Size words without a matching portion scale the typical serving. */
    private val SIZES = mapOf("small" to 0.75, "medium" to 1.0, "large" to 1.35, "extra large" to 1.6)

    /** A plain "1 bun" means the usual size, not "1 miniature/small" or "1 large". */
    private val SIZE_WORDS = listOf("mini", "small", "large", "jumbo", "slider", "snack", "bite")

    private val VOLUME = listOf("cup", "tbsp", "tablespoon", "tsp", "teaspoon", "fl oz", "oz", "ml", "quantity not specified")

    private fun isCountable(label: String): Boolean {
        val l = label.lowercase().replace(Regex("""\([^)]*\)"""), "")
        return VOLUME.none { it in l } && !l.startsWith("100 g")
    }

    private fun portionHasUnit(label: String, unit: String): Boolean {
        val l = " " + label.lowercase().replace(",", " ") + " "
        val names = when (unit) {
            "tbsp" -> listOf("tbsp", "tablespoon")
            "tsp" -> listOf("tsp", "teaspoon")
            "cup" -> listOf("cup")
            "glass" -> listOf("glass", "cup")
            "mug" -> listOf("mug", "cup")
            "extra large" -> listOf("extra large", "jumbo")
            else -> listOf(unit)
        }
        return names.any { n -> Regex("""[\s(]${Regex.escape(n)}e?s?[\s),]""").containsMatchIn(l) } &&
            !(unit == "cup" && "fl oz" in l && "cup" !in l)
    }

    private fun unitLabel(portion: String, unit: String): String {
        val l = portion.lowercase()
        return when (unit) {
            "large", "medium", "small", "extra large" -> l.replaceFirst(Regex("""^[\d./ ]+"""), "").ifBlank { unit }
            else -> unit
        }
    }

    private val PLURALS = mapOf("glass" to "glasses", "cup" to "cups", "slice" to "slices", "piece" to "pieces", "can" to "cans",
        "bottle" to "bottles", "bar" to "bars", "bowl" to "bowls", "mug" to "mugs", "scoop" to "scoops", "handful" to "handfuls",
        "serving" to "servings", "stick" to "sticks", "packet" to "packets", "plate" to "plates")

    private fun plural(unit: String, amount: Double): String = if (amount > 1.0) PLURALS[unit] ?: unit else unit

    fun num(v: Double): String = when {
        abs(v - v.roundToInt()) < 1e-6 -> v.roundToInt().toString()
        abs(v - 0.5) < 1e-6 -> "½"
        abs(v - 0.25) < 1e-6 -> "¼"
        abs(v - 0.75) < 1e-6 -> "¾"
        else -> String.format(Locale.US, "%.1f", v)
    }
}
