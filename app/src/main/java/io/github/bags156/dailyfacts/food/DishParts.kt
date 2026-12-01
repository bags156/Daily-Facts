package io.github.bags156.dailyfacts.food

import java.util.Locale

/**
 * A restaurant dish's menu description to its parts with typical US restaurant portions, without AI:
 * "Pulled Pork Topped with Jalapeño Cheddar Sausage, Coleslaw, BBQ Sauce" on a sandwich ->
 * 5 oz pulled pork, 2 oz smoked sausage, ½ cup coleslaw, 2 tbsp barbecue sauce, 1 hamburger bun.
 * Also the fallback when the on-device AI is off, busy or gives an unusable answer.
 */
object DishParts {
    enum class Kind { Sandwich, Slider, Taco, Burrito, Bowl, Plate, Salad, Nachos, Other }

    private data class Rule(val keys: List<String>, val query: String, val amount: Double, val unit: String?)

    /** Meats: [amount] is ounces for the main meat of a sandwich; later meats get 2 oz. */
    private val MEATS = listOf(
        Rule(listOf("bacon burnt ends", "pork belly burnt ends"), "bacon", 1.5, "oz"),
        Rule(listOf("smash burger", "burger patty", "beef patty", "patty", "patties", "burger"), "ground beef patty", 4.0, "oz"),
        Rule(listOf("burnt ends"), "beef brisket", 3.0, "oz"),
        Rule(listOf("brisket"), "beef brisket", 5.0, "oz"),
        Rule(listOf("pulled pork", "pork shoulder", "carnitas", "al pastor", "pork butt"), "pulled pork", 5.0, "oz"),
        Rule(listOf("sausage", "hot link", "kielbasa", "bratwurst", "brat", "andouille", "chorizo"), "smoked sausage", 4.0, "oz"),
        Rule(listOf("fried chicken", "chicken tender", "chicken strip", "crispy chicken", "nashville hot chicken", "chicken finger"), "fried chicken breast", 5.0, "oz"),
        Rule(listOf("grilled chicken"), "grilled chicken breast", 5.0, "oz"),
        Rule(listOf("smoked chicken", "pulled chicken", "chicken"), "roasted chicken breast", 5.0, "oz"),
        Rule(listOf("smoked turkey", "turkey"), "smoked turkey", 4.0, "oz"),
        Rule(listOf("pastrami"), "pastrami", 5.0, "oz"),
        Rule(listOf("corned beef"), "corned beef", 5.0, "oz"),
        Rule(listOf("roast beef", "prime rib", "tri tip", "tri-tip", "barbacoa", "shredded beef"), "roast beef", 5.0, "oz"),
        Rule(listOf("steak", "ribeye", "sirloin", "carne asada", "philly"), "beef steak", 5.0, "oz"),
        Rule(listOf("rib", "ribs"), "pork ribs", 8.0, "oz"),
        Rule(listOf("ham"), "ham", 3.0, "oz"),
        Rule(listOf("bologna"), "bologna", 3.0, "oz"),
        Rule(listOf("meatball"), "meatballs", 4.0, "oz"),
        Rule(listOf("catfish"), "fried catfish", 5.0, "oz"),
        Rule(listOf("salmon"), "salmon", 5.0, "oz"),
        Rule(listOf("shrimp"), "shrimp", 4.0, "oz"),
        Rule(listOf("tilapia", "cod", "mahi", "whitefish", "fish"), "fish", 5.0, "oz"),
        Rule(listOf("bacon"), "bacon", 2.0, "slice"),
        Rule(listOf("tofu"), "tofu", 4.0, "oz"),
        Rule(listOf("fried egg", "egg"), "fried egg", 1.0, null),
    )

    private val OTHERS = listOf(
        // cheese
        Rule(listOf("pimento cheese"), "pimento cheese", 2.0, "tbsp"),
        Rule(listOf("queso"), "cheese dip", 0.25, "cup"),
        Rule(listOf("mac-n-cheese", "macaroni"), "macaroni or noodles with cheese", 0.5, "cup"),
        Rule(listOf("american cheese"), "american cheese", 1.0, "slice"),
        Rule(listOf("pepper jack", "cheddar", "swiss", "provolone", "mozzarella", "monterey jack", "colby", "gouda", "muenster", "white cheese"), "cheddar cheese", 1.0, "oz"),
        Rule(listOf("parmesan"), "parmesan cheese", 1.0, "tbsp"),
        Rule(listOf("cream cheese"), "cream cheese", 1.0, "tbsp"),
        Rule(listOf("cheese"), "cheddar cheese", 1.0, "oz"),
        // sauces
        Rule(listOf("bbq sauce", "barbecue sauce", "bbq"), "barbecue sauce", 2.0, "tbsp"),
        Rule(listOf("ranch"), "ranch dressing", 2.0, "tbsp"),
        Rule(listOf("honey mustard"), "honey mustard dressing", 1.0, "tbsp"),
        Rule(listOf("mayo", "mayonnaise", "aioli", "dijonnaise", "remoulade", "comeback", "special sauce", "burger sauce", "secret sauce", "white sauce", "tartar"), "mayonnaise", 1.0, "tbsp"),
        Rule(listOf("mustard"), "mustard", 1.0, "tsp"),
        Rule(listOf("ketchup"), "ketchup", 1.0, "tbsp"),
        Rule(listOf("buffalo", "hot sauce"), "hot sauce", 1.0, "tbsp"),
        Rule(listOf("gravy"), "gravy", 0.25, "cup"),
        Rule(listOf("guacamole", "guac"), "guacamole", 2.0, "tbsp"),
        Rule(listOf("salsa", "pico"), "salsa", 2.0, "tbsp"),
        Rule(listOf("sour cream", "crema"), "sour cream", 2.0, "tbsp"),
        Rule(listOf("dressing", "vinaigrette"), "salad dressing", 2.0, "tbsp"),
        Rule(listOf("pesto"), "pesto", 1.0, "tbsp"),
        Rule(listOf("honey"), "honey", 1.0, "tbsp"),
        Rule(listOf("syrup"), "pancake syrup", 2.0, "tbsp"),
        Rule(listOf("peanut butter"), "peanut butter", 2.0, "tbsp"),
        Rule(listOf("butter"), "butter", 1.0, "tsp"),
        Rule(listOf("sauce"), "barbecue sauce", 2.0, "tbsp"),
        // vegetables and sides inside the dish
        Rule(listOf("coleslaw", "slaw"), "coleslaw", 0.5, "cup"),
        Rule(listOf("fried onion", "onion straw", "onion string", "crispy onion", "onion ring"), "onion rings", 1.0, "oz"),
        Rule(listOf("charred onion", "grilled onion", "caramelized onion", "sauteed onion"), "cooked onions", 1.0, "oz"),
        Rule(listOf("onion"), "raw onion", 0.5, "oz"),
        Rule(listOf("pickle"), "pickles", 1.0, "oz"),
        Rule(listOf("jalapeño", "jalapeno", "jalapenos"), "jalapeno peppers", 1.0, "tbsp"),
        Rule(listOf("lettuce", "greens", "spring mix", "romaine"), "iceberg lettuce", 0.5, "cup"),
        Rule(listOf("tomato"), "tomato", 2.0, "slice"),
        Rule(listOf("avocado"), "avocado", 2.0, "oz"),
        Rule(listOf("mushroom"), "cooked mushrooms", 1.0, "oz"),
        Rule(listOf("pepper"), "cooked peppers", 1.0, "oz"),
        Rule(listOf("spinach"), "spinach", 0.5, "cup"),
        Rule(listOf("corn"), "corn", 0.25, "cup"),
        Rule(listOf("french fries", "fries"), "french fries", 1.0, "medium"),
        Rule(listOf("tater tot", "tots"), "tater tots", 1.0, "serving"),
        Rule(listOf("tortilla chips", "chips"), "tortilla chips", 1.0, "oz"),
        Rule(listOf("rice"), "rice", 1.0, "cup"),
        Rule(listOf("baked beans"), "baked beans", 0.5, "cup"),
        Rule(listOf("black beans"), "black beans", 0.5, "cup"),
        Rule(listOf("refried beans"), "refried beans", 0.5, "cup"),
        Rule(listOf("pinto beans", "beans"), "beans", 0.5, "cup"),
        Rule(listOf("mashed potato"), "mashed potatoes", 1.0, "cup"),
        Rule(listOf("baked potato", "potato"), "baked potato", 1.0, null),
        Rule(listOf("cornbread"), "cornbread", 1.0, "piece"),
    )

    /** The base of a bowl is a full serving: amount and unit. */
    private val BASES = mapOf(
        "macaroni or noodles with cheese" to (1.5 to "cup"), "rice" to (1.5 to "cup"), "french fries" to (1.0 to "large"),
        "tater tots" to (2.0 to "serving"), "baked potato" to (1.0 to "large"), "mashed potatoes" to (1.5 to "cup"), "beans" to (1.0 to "cup"),
    )

    /** Bread named in the description, and what to look up for it. */
    private val BREADS = listOf(
        Rule(listOf("texas toast"), "texas toast", 2.0, "slice"),
        Rule(listOf("hoagie", "sub roll", "french roll", "baguette"), "hoagie roll", 1.0, null),
        Rule(listOf("biscuit"), "biscuit", 1.0, null),
        Rule(listOf("croissant"), "croissant", 1.0, null),
        Rule(listOf("bagel"), "bagel", 1.0, null),
        Rule(listOf("sourdough", "rye", "white bread", "wheat bread", "potato bread", "sliced bread", "bread", "toast"), "bread", 2.0, "slice"),
        Rule(listOf("wrap", "tortilla"), "flour tortilla", 1.0, "large"),
        Rule(listOf("brioche", "potato bun", "pretzel bun", "kaiser", "bun", "roll"), "hamburger bun", 1.0, null),
    )

    private val COMPOUNDS = listOf(
        "mac and cheese" to "mac-n-cheese", "mac & cheese" to "mac-n-cheese", "mac n cheese" to "mac-n-cheese", "mac 'n' cheese" to "mac-n-cheese",
        "mac n' cheese" to "mac-n-cheese", "biscuits and gravy" to "biscuit, gravy", "peanut butter and jelly" to "peanut butter, jelly",
        "salt and pepper" to "", "sweet and sour" to "sweet-sour", "sweet & sour" to "sweet-sour",
    )

    private val CHOICE = Regex("""(?:served\s+)?(?:with\s+)?(?:your\s+)?choice\s+of\s+[^.;]*[.;]?""", RegexOption.IGNORE_CASE)
    private val UPSELL = Regex("""\badd\s+[^.;]*?\$\d[^.;]*[.;]?""", RegexOption.IGNORE_CASE)
    private val FILLER = Regex("""\b(house[- ]made|homemade|house|fresh|our|signature|famous|classic|piled high|loaded|topped|smothered|drizzled|tossed|served|finished|dressed|layered|stacked|all natural|local|choice)\b""", RegexOption.IGNORE_CASE)

    /** True when the menu says a side (or other choice) comes with it but doesn't say which. */
    fun hasChoice(description: String): Boolean = CHOICE.containsMatchIn(description)

    fun kind(name: String, description: String, section: String? = null): Kind {
        val fromName = kindOf(name.lowercase(Locale.US))
        if (fromName != Kind.Other) return fromName
        val d = description.lowercase(Locale.US)
        val fromSection = section?.lowercase(Locale.US)?.let { s ->
            if (Regex("""\bbowls?\b""").containsMatchIn(s)) Kind.Bowl else kindOf(s)
        } ?: Kind.Other
        return when {
            fromSection != Kind.Other -> fromSection
            Regex("""\b(bun|roll|bread|texas toast|brioche)\b""").containsMatchIn(d) -> Kind.Sandwich
            // BBQ joints name their sandwiches ("Woo Pig"): a meat topped with slaw or pickles is a sandwich.
            Regex("""\btopped with\b""").containsMatchIn(d) && Regex("""\b(slaw|coleslaw|pickles?|onions?)\b""").containsMatchIn(d) -> Kind.Sandwich
            else -> Kind.Other
        }
    }

    private fun kindOf(n: String): Kind = when {
        Regex("""\bsliders?\b""").containsMatchIn(n) -> Kind.Slider
        Regex("""\btacos?\b""").containsMatchIn(n) -> Kind.Taco
        Regex("""\b(burritos?|wraps?|quesadillas?)\b""").containsMatchIn(n) -> Kind.Burrito
        Regex("""\bnachos?\b""").containsMatchIn(n) -> Kind.Nachos
        Regex("""\bsalads?\b""").containsMatchIn(n) -> Kind.Salad
        Regex("""\b(bowls?|bake|potato)\b""").containsMatchIn(n) -> Kind.Bowl
        Regex("""\b(plates?|platters?|dinners?|combos?|by the pound)\b""").containsMatchIn(n) -> Kind.Plate
        Regex("""\b(sandwich(es)?|burgers?|sammies?|melts?|subs?|hoagies?|po'? ?boys?|clubs?|blts?|cheesesteaks?|dogs?)\b""").containsMatchIn(n) -> Kind.Sandwich
        else -> Kind.Other
    }

    /** How many tacos or sliders: "Tacos (3)", "three tacos". */
    private fun count(name: String, default: Int): Int {
        val n = name.lowercase(Locale.US)
        Regex("""\((\d)\)|\b(\d)\s*(?:tacos?|sliders?)""").find(n)?.let { m -> (m.groupValues[1].ifEmpty { m.groupValues[2] }).toIntOrNull()?.let { return it.coerceIn(1, 6) } }
        val words = mapOf("two" to 2, "three" to 3, "four" to 4, "trio" to 3, "duo" to 2)
        words.entries.firstOrNull { Regex("""\b${it.key}\b""").containsMatchIn(n) }?.let { return it.value }
        return default
    }

    /** A weight given in the text: "6 oz", "half pound", "1/2 lb". */
    private fun statedOz(part: String): Double? {
        val p = part.lowercase(Locale.US)
        Regex("""(\d+(?:\.\d+)?)\s*-?\s*(?:oz|ounce)""").find(p)?.let { return it.groupValues[1].toDoubleOrNull() }
        Regex("""(1/2|half|1/4|quarter|1/3|third|one|1|two|2)\s*-?\s*(?:a\s+)?(?:lb|pound)""").find(p)?.let { m ->
            return when (m.groupValues[1]) { "1/2", "half" -> 8.0; "1/4", "quarter" -> 4.0; "1/3", "third" -> 5.3; "one", "1" -> 16.0; else -> 32.0 }
        }
        return null
    }

    fun guess(name: String, description: String, section: String? = null): List<ParsedItem> {
        val kind = kind(name, description, section)
        val desc = UPSELL.replace(CHOICE.replace(description, " "), " ")
            .replace(Regex("""\$\s?\d+(?:\.\d{2})?"""), " ")
            .replace(Regex("""\b(out of stock|sold out)\b""", RegexOption.IGNORE_CASE), " ")
        // A dish with no description is described by its name ("Brisket Sandwich").
        val source = if (desc.isBlank() || desc.trim().length < 4) name else desc
        var lower = " " + source.lowercase(Locale.US) + " "
        for ((from, to) in COMPOUNDS) lower = lower.replace(from, to)
        val parts = lower.split(Regex(""",|;|\.|\s+and\s+|\s+&\s+|\s+with\s+|\s+w/\s+|\s+on\s+(?:a\s+|an\s+)?|\s+over\s+|\s+plus\s+|\s+or\s+"""))
            .map { it.trim() }.filter { it.isNotBlank() }

        val out = ArrayList<ParsedItem>()
        var meats = 0
        var bread: Rule? = null
        val n = when (kind) { Kind.Taco -> count(name, 2); Kind.Slider -> count(name, 3); else -> 1 }
        val doubled = Regex("""\b(double|two patties|2 patties)\b""").containsMatchIn(lower) || Regex("""\bdouble\b""", RegexOption.IGNORE_CASE).containsMatchIn(name)

        for (raw in parts) {
            val part = raw.replace(Regex("""^(?:a|an|the|some|your)\s+"""), "")
            val breadRule = BREADS.firstOrNull { r -> r.keys.any { contains(part, it) } }
                ?.takeUnless { kind == Kind.Taco && it.query == "flour tortilla" }
            if (kind == Kind.Taco && contains(part, "tortilla")) continue
            if (breadRule != null) {
                if (bread == null) bread = breadRule
                // A part that only names the bread ("potato bun") adds nothing else.
                if (MEATS.none { m -> m.keys.any { contains(part, it) } }) continue
            }
            val meat = MEATS.firstOrNull { r -> r.keys.any { contains(part, it) } }
            if (meat != null) {
                val first = meats == 0
                meats++
                val oz = statedOz(part) ?: when {
                    meat.unit != "oz" -> null
                    kind == Kind.Taco -> 2.0 * n
                    kind == Kind.Slider -> 1.5 * n
                    first && kind in setOf(Kind.Plate, Kind.Bowl) -> 6.0
                    first && kind in setOf(Kind.Salad, Kind.Burrito, Kind.Nachos) -> 4.0
                    first -> meat.amount * if (doubled && meat.query == "ground beef patty") 2 else 1
                    meat.query == "ground beef patty" -> meat.amount
                    kind in setOf(Kind.Plate, Kind.Bowl) -> 4.0
                    else -> 2.0
                }
                out += if (oz != null) item(part, meat.query, oz, "oz") else item(part, meat.query, meat.amount, meat.unit)
                continue
            }
            val other = OTHERS.firstOrNull { r -> r.keys.any { contains(part, it) } }
            if (other != null) {
                // The base of a bowl ("mac and cheese topped with brisket") is a full serving.
                val base = BASES[other.query]?.takeIf { kind == Kind.Bowl && out.isEmpty() }
                val scale = if (kind == Kind.Taco || kind == Kind.Slider) (n * 0.5).coerceAtLeast(1.0) else 1.0
                out += if (base != null) item(part, other.query, base.first, base.second) else item(part, other.query, other.amount * scale, other.unit)
                continue
            }
        }
        if (out.none { it.query in setOf("barbecue sauce") } && kind == Kind.Sandwich && Regex("""\bbbq\b|barbecue""").containsMatchIn(lower) && meats > 0) {
            // "BBQ Pork Sandwich": sauced
            out += item("bbq sauce", "barbecue sauce", 2.0, "tbsp")
        }
        // The bread the dish comes on, even when the menu doesn't mention it.
        val b = bread
        when {
            b != null -> out += item(b.keys.first { contains(lower, it) }, b.query, b.amount * if (kind == Kind.Slider) n * 0.6 else 1.0, b.unit)
            kind == Kind.Sandwich -> out += item("bun", "hamburger bun", 1.0, null)
            kind == Kind.Slider -> out += item("slider buns", "hamburger bun", n * 0.6, null)
            kind == Kind.Taco -> out += item("tortillas", if ("corn" in lower) "corn tortilla" else "flour tortilla", n.toDouble(), "small")
            kind == Kind.Burrito -> out += item("tortilla", "flour tortilla", 1.0, "large")
            kind == Kind.Nachos && out.none { it.query == "tortilla chips" } -> out += item("chips", "tortilla chips", 3.0, "oz")
        }
        return out.distinctBy { it.query + "|" + it.text }
    }

    private fun item(text: String, query: String, amount: Double, unit: String?): ParsedItem {
        val label = text.trim().replace(FILLER, " ").replace(Regex("""\s+"""), " ").trim().ifBlank { query }
        return ParsedItem(
            text = label.replaceFirstChar { it.titlecase(Locale.US) },
            query = query,
            amount = amount,
            unit = unit,
            grams = FoodParser.gramsFor(amount, unit),
        )
    }

    private fun contains(text: String, key: String): Boolean = Regex("""(?<![a-z])${Regex.escape(key)}(?:e?s)?(?![a-z])""").containsMatchIn(text)
}
