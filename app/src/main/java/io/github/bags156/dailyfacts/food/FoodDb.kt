package io.github.bags156.dailyfacts.food

import io.github.bags156.dailyfacts.data.Food
import io.github.bags156.dailyfacts.data.NUTRIENTS
import io.github.bags156.dailyfacts.data.newId
import java.io.InputStream
import java.util.zip.GZIPInputStream
import kotlin.math.ln
import kotlin.math.roundToInt

data class Portion(val label: String, val grams: Double) {
    /** The number at the start of the label ("1/2 cup" -> 0.5), 1 when there is none. */
    val count: Double get() = leadingAmount(label) ?: 1.0
}

/** One food from USDA FoodData Central: nutrients per 100 g (NaN when not reported) and household portions. */
class DbFood(
    val fdcId: Int,
    /** True for FNDDS survey foods ("as eaten"), false for SR Legacy ingredients. */
    val survey: Boolean,
    val description: String,
    val category: String,
    val per100: DoubleArray,
    val portions: List<Portion>,
) {
    val kcalPer100: Double get() = per100[0]

    fun nutrientsFor(grams: Double): Map<String, Double> = buildMap {
        NUTRIENTS.forEachIndexed { i, n -> if (!per100[i].isNaN()) put(n.key, per100[i] * grams / 100.0) }
    }

    fun toFood(grams: Double, portion: String, meal: String): Food {
        val nu = nutrientsFor(grams)
        return Food(
            id = newId(),
            name = description.take(120),
            kcal = (nu["kcal"] ?: 0.0).roundToInt(),
            protein = (nu["pro"] ?: 0.0).roundToInt(),
            meal = meal,
            grams = grams,
            portion = portion,
            fdcId = fdcId,
            nutrients = nu,
            waterOz = io.github.bags156.dailyfacts.data.Hydration.waterOz(description, grams, nu["kcal"] ?: 0.0, portion),
        )
    }
}

/** The whole food table in memory with a small inverted index for search. ~13k foods. */
class FoodDb(val foods: List<DbFood>) {
    private val docSeq: List<List<String>> = foods.map { tokens(stripQualifiers(it.description)) }
    private val docTokens: List<Set<String>> = docSeq.map { it.toSet() }
    private val headSeq: List<List<String>> = foods.map { tokens(it.description.substringBefore(',')) }
    private val headTokens: List<Set<String>> = headSeq.map { it.toSet() }
    private val neutralCount: IntArray = IntArray(foods.size) { i -> docTokens[i].count { it in NEUTRAL } }
    private val firstToken: List<String?> = docSeq.map { it.firstOrNull() }
    private val branded: BooleanArray = BooleanArray(foods.size) { i -> BRAND.containsMatchIn(foods[i].description) }
    private val rawPenalized: BooleanArray = BooleanArray(foods.size) { i ->
        val c = foods[i].category.lowercase()
        listOf("egg", "poultry", "beef", "pork", "fish", "meat", "chicken", "lamb", "turkey", "sausage").any { it in c }
    }
    private val skinNotEaten: BooleanArray = BooleanArray(foods.size) { i -> "not eaten" in foods[i].description.lowercase() }
    private val withoutSauce: BooleanArray = BooleanArray(foods.size) { i -> "without sauce" in foods[i].description.lowercase() }
    /** Words outside "on white bun", "with cheese", "in sauce": what the food is rather than what comes with it. */
    private val mainTokens: List<Set<String>> = foods.map { mainWords(stripQualifiers(it.description)) }

    /** What the food is, by its name's last noun before "with"/"on": "Salad dressing" -> dressing, "Pizza with pepperoni" -> pizza. */
    private val docNoun: Array<String?> = Array(foods.size) { i -> nounOf(stripQualifiers(foods[i].description)) }
    private val fruitOrVeg: BooleanArray = BooleanArray(foods.size) { i ->
        val c = foods[i].category.lowercase()
        listOf("fruit", "apple", "banana", "berr", "citrus", "melon", "grape", "peach", "pear").any { it in c }
    }
    private val index: Map<String, IntArray>
    private val idf: Map<String, Double>

    init {
        val postings = HashMap<String, MutableList<Int>>()
        docTokens.forEachIndexed { i, ts -> ts.forEach { postings.getOrPut(it) { mutableListOf() }.add(i) } }
        index = postings.mapValues { it.value.toIntArray() }
        val n = foods.size.coerceAtLeast(1).toDouble()
        idf = postings.mapValues { ln(1 + n / it.value.size) }
    }

    fun byId(fdcId: Int): DbFood? = foods.firstOrNull { it.fdcId == fdcId }

    /**
     * Best matches first. Every query word that matches counts (rarer words more), all words matching
     * counts most, and a food whose main name is exactly what you typed ("Banana, raw" for "banana")
     * beats one that only contains it ("Banana chips"). [unitHint] favors foods that come in that
     * portion ("medium" fries -> the fast-food order sizes).
     */
    fun search(query: String, limit: Int = 8, unitHint: String? = null): List<DbFood> {
        val q = expand(tokens(query)).distinct()
        if (q.isEmpty()) return emptyList()
        val scores = HashMap<Int, Double>()
        val matched = HashMap<Int, Int>()
        for (t in q) {
            val w = idf[t] ?: continue
            for (d in index[t] ?: continue) {
                scores[d] = (scores[d] ?: 0.0) + w
                matched[d] = (matched[d] ?: 0) + 1
            }
        }
        val qs = q.toSet()
        val bigrams = q.zipWithNext().toSet()
        // The last word before "with"/"on" names the food ("hamburger bun" is a bun, "coffee with milk" is coffee).
        // Dishes named "X and Y" are listed as "X with Y", so they don't get this treatment.
        val headNoun = if (" and " in query.lowercase()) null else tokens(query.lowercase().split(" with ", " on ").first()).lastOrNull()
        val headForms = headNoun?.let { (SYNONYMS[it] ?: emptyList()).toSet() + it }.orEmpty()
        val cooking = qs.any { it in COOKING }
        // Household units favor foods that come in them ("medium" fries); weights say nothing about the food.
        val hint = unitHint?.lowercase()?.takeIf { it !in setOf("g", "kg", "oz", "lb", "ml", "l", "fl oz") }?.let {
            when (it) { "tbsp" -> "tablespoon"; "tsp" -> "teaspoon"; else -> it }
        }
        val hintShort = when (hint) { "tablespoon" -> "tbsp"; "teaspoon" -> "tsp"; else -> hint }
        val ranked = scores.entries.map { (d, base) ->
            val m = matched.getValue(d)
            val coverage = m.toDouble() / q.size
            var s = base * (0.3 + 0.7 * coverage * coverage)
            // Filler words ("whole", "plain") don't count against a food, unless you typed them (then they matched).
            val extra = docTokens[d].size - m - (if (neutralCount[d] > 0) docTokens[d].count { it in NEUTRAL && it !in qs } else 0)
            s /= 1 + 0.07 * extra.coerceAtLeast(0)
            val head = headTokens[d]
            when {
                head.isNotEmpty() && headSeq[d] == q -> s *= 2.0
                head.isNotEmpty() && head == qs -> s *= 1.6
                head.isNotEmpty() && qs.containsAll(head) -> s *= 1.4
                else -> repeat(head.count { it !in qs }) { s *= 0.8 }
            }
            if (firstToken[d] in qs) s *= 1.2
            repeat(docSeq[d].zipWithNext().count { it in bigrams }) { s *= 1.15 }
            if (q.size >= 2 && containsRun(docSeq[d], q)) s *= 1.3
            if (headForms.isNotEmpty() && headForms.none { it in mainTokens[d] }) s *= 0.45
            // The food's own name ends in a different noun: "Salad dressing" is a dressing, "Chicken salad" a salad.
            val noun = docNoun[d]
            if (headForms.isNotEmpty() && noun != null && noun !in headForms && headTokens[d].any { it in headForms } && headSeq[d] != q) s *= 0.5
            val f = foods[d]
            if (f.survey) s *= 1.15
            if (NFS.containsMatchIn(f.description)) s *= 1.12
            if (branded[d]) s *= 0.75
            if ("raw" in docTokens[d] && !cooking && "raw" !in qs) {
                if (rawPenalized[d]) s *= 0.7 else if (fruitOrVeg[d]) s *= 1.1
            }
            for ((word, factor) in PENALTIES) {
                if (word == "sauce" && withoutSauce[d]) continue
                if (word in docTokens[d] && word !in qs) s *= factor
            }
            if (withoutSauce[d] && "sauce" !in qs) s *= 1.05
            // Grilled or baked chicken is usually eaten without the skin; fried and breaded with the coating.
            val coated = qs.any { it in COATED }
            if ("skin" !in qs && ("skin" in docTokens[d] || "coating" in docTokens[d])) {
                s *= if (skinNotEaten[d] != coated) 1.15 else 0.95
            }
            if (hint != null && f.portions.any { p -> p.label.lowercase().let { l -> hint in l || hintShort!! in l } }) s *= 1.3
            d to s
        }.sortedByDescending { it.second }
        return ranked.take(limit).map { foods[it.first] }
    }

    companion object {
        fun load(input: InputStream): FoodDb {
            val foods = ArrayList<DbFood>(14000)
            GZIPInputStream(input).bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    if (line.isEmpty() || line.startsWith("#")) continue
                    val c = line.split('\t')
                    if (c.size < 5) continue
                    val vals = c[4].split(',')
                    val per100 = DoubleArray(NUTRIENTS.size) { i -> vals.getOrNull(i)?.toDoubleOrNull() ?: Double.NaN }
                    if (per100[0].isNaN()) continue
                    val portions = c.getOrNull(5).orEmpty().split('|').mapNotNull { p ->
                        val k = p.lastIndexOf('~')
                        if (k <= 0) null else p.substring(k + 1).toDoubleOrNull()?.takeIf { it > 0 }?.let { Portion(p.substring(0, k), it) }
                    }
                    foods += DbFood(c[0].toIntOrNull() ?: continue, c[1] == "S", c[2], c[3], per100, portions)
                }
            }
            return FoodDb(foods)
        }

        private val STOP = setOf("with", "and", "of", "the", "a", "an", "in", "on", "or", "from", "for", "to", "ns", "nfs", "as", "made", "type", "my", "some")

        /** Words that don't make a food more specific than what you typed. */
        private val NEUTRAL = setOf("whole", "cooked", "plain", "regular", "prepared", "fresh")

        private val NFS = Regex("""\bNFS\b""")

        /** Upper-case brand names in SR Legacy ("CHOBANI", "DIGIORNO"). */
        private val BRAND = Regex("""\b[A-Z][A-Z'&]{3,}\b""")

        private val COATED = setOf("fried", "breaded", "coated", "battered", "crispy")

        private val COOKING = setOf("cooked", "fried", "baked", "grilled", "roast", "boiled", "steamed", "scrambled", "poached", "broiled", "toast", "sauteed")

        /** FNDDS qualifiers that say nothing about which food it is. */
        private val QUALIFIERS = listOf(
            "ns as to fat type", "ns as to fat", "ns as to cooking method", "ns as to type of crust", "ns as to major flour",
            "no added fat", "fat not added in cooking", "ns as to whether", "ns as to type", "from fast food / restaurant",
        )

        fun stripQualifiers(description: String): String {
            var d = description.lowercase()
            for (q in QUALIFIERS) d = d.replace(q, " ")
            return d
        }

        /** Words that usually mean a form you didn't eat, unless you said so. */
        private val PENALTIES = listOf(
            "babyfood" to 0.15, "infant" to 0.15, "formula" to 0.3, "toddler" to 0.3, "industrial" to 0.35,
            "dehydrated" to 0.5, "powder" to 0.6, "unprepared" to 0.55, "concentrate" to 0.65, "dry" to 0.75,
            "frozen" to 0.85, "canned" to 0.9, "imitation" to 0.6, "substitute" to 0.6, "uncooked" to 0.7,
            "school" to 0.6, "sauce" to 0.85, "breaded" to 0.85, "gravy" to 0.85, "glutinous" to 0.8, "diet" to 0.85,
            "stuffed" to 0.85, "decaffeinated" to 0.8, "flavored" to 0.85, "candied" to 0.8, "pickled" to 0.7, "smoked" to 0.85,
            "juice" to 0.7, "cider" to 0.6, "nectar" to 0.6, "chip" to 0.8, "pudding" to 0.8, "dried" to 0.85,
            "rum" to 0.4, "vodka" to 0.4, "whiskey" to 0.4, "brandy" to 0.4, "gin" to 0.4, "tequila" to 0.4, "wine" to 0.5,
            "beer" to 0.5, "liqueur" to 0.4, "cocktail" to 0.5, "salad" to 0.8, "sandwich" to 0.85, "casserole" to 0.85,
            "meatless" to 0.15, "vegetarian" to 0.5, "tender" to 0.85, "nugget" to 0.85, "patty" to 0.85, "bao" to 0.6,
            "miniature" to 0.8,
        )

        private val SYNONYMS = mapOf(
            "coke" to listOf("soft", "drink", "cola"), "pepsi" to listOf("soft", "drink", "cola"), "pop" to listOf("soft", "drink"),
            "soda" to listOf("soft", "drink"), "toast" to listOf("toast", "bread"),
            "salmon" to listOf("salmon", "fish"), "tuna" to listOf("tuna", "fish"), "tilapia" to listOf("tilapia", "fish"),
            "cod" to listOf("cod", "fish"), "trout" to listOf("trout", "fish"), "catfish" to listOf("catfish", "fish"),
            "halibut" to listOf("halibut", "fish"), "mahi" to listOf("mahi", "fish"),
            "oj" to listOf("orange", "juice"), "pb" to listOf("peanut", "butter"), "pbj" to listOf("peanut", "butter", "jelly", "sandwich"),
            "burger" to listOf("hamburger"), "mac" to listOf("mac", "macaroni"), "yoghurt" to listOf("yogurt"), "donut" to listOf("doughnut"),
            "ketchup" to listOf("ketchup", "catsup"), "bbq" to listOf("barbecue"), "veggie" to listOf("vegetable"), "veggy" to listOf("vegetable"),
            "steak" to listOf("beef", "steak"), "hotdog" to listOf("frankfurter"), "fry" to listOf("french", "fry"),
            "omelette" to listOf("omelet"), "breaded" to listOf("breaded", "coated"), "battered" to listOf("coated"),
            "crispy" to listOf("coated", "fried"), "taters" to listOf("potato"), "spuds" to listOf("potato"), "nugget" to listOf("nugget", "chicken"),
            // Sparkling waters by brand: USDA lists them as "Water, carbonated, flavored".
            "lacroix" to listOf("water", "carbonated", "flavored"), "croix" to listOf("water", "carbonated", "flavored"),
            "bubly" to listOf("water", "carbonated", "flavored"), "spindrift" to listOf("water", "carbonated", "flavored"),
            "waterloo" to listOf("water", "carbonated", "flavored"), "seltzer" to listOf("seltzer", "water", "carbonated"),
            "sparkling" to listOf("sparkling", "carbonated"), "fizzy" to listOf("carbonated"), "perrier" to listOf("water", "carbonated"),
            "pellegrino" to listOf("water", "carbonated"), "topo" to listOf("water", "carbonated"),
        )

        fun expand(ts: List<String>): List<String> = ts.flatMap { SYNONYMS[it] ?: listOf(it) }

        private val PREPOSITIONS = setOf("on", "with", "without", "in", "topped", "w")

        /** Tokens of each comma part up to its first "on"/"with"/"in": "Hamburger, on white bun" -> {hamburger}. */
        fun mainWords(description: String): Set<String> =
            description.lowercase().split(',').flatMap { part ->
                val words = part.replace(NON_WORD, " ").split(' ').filter { it.isNotBlank() }
                tokens(words.takeWhile { it !in PREPOSITIONS }.joinToString(" "))
            }.toSet()

        /** Words that name how a dish is served, not what it is ("Ramen bowl" is ramen). */
        private val SERVING_WORDS = setOf("bowl", "plate", "platter", "combo", "meal", "dinner", "nfs", "ns", "type", "style")

        fun nounOf(description: String): String? {
            // "Big Mac (McDonalds)": the brand in brackets isn't the food.
            val first = description.lowercase().substringBefore(',').replace(Regex("""\(.*?\)"""), " ")
            val words = first.replace(NON_WORD, " ").split(' ').filter { it.isNotBlank() }.takeWhile { it !in PREPOSITIONS }
            return tokens(words.joinToString(" ")).lastOrNull { it !in SERVING_WORDS }
        }

        /** True when [run] appears in [seq] as consecutive words. */
        fun containsRun(seq: List<String>, run: List<String>): Boolean =
            run.isNotEmpty() && (0..seq.size - run.size).any { i -> run.indices.all { seq[i + it] == run[it] } }

        private val NON_WORD = Regex("[^a-z0-9 ]")

        fun tokens(s: String): List<String> =
            s.lowercase().replace(NON_WORD, " ").split(' ')
                .filter { it.isNotBlank() }
                .map(::stem)
                .filter { it !in STOP }

        /** How many of the words you typed a food's description has: "fried egg" -> 2 for a fried egg, 1 for a boiled one. */
        fun coverage(description: String, typed: String): Int {
            val have = expand(tokens(description)).toSet()
            return tokens(typed).count { w -> w in have || (SYNONYMS[w]?.any { it in have } == true) }
        }

        fun stem(w: String): String = when {
            w == "toasted" -> "toast"
            w == "roasted" -> "roast"
            w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
            w.length > 4 && w.endsWith("oes") -> w.dropLast(2)
            w.length > 4 && (w.endsWith("ches") || w.endsWith("shes") || w.endsWith("xes")) -> w.dropLast(2)
            w.length > 3 && w.endsWith("s") && !w.endsWith("ss") && !w.endsWith("us") -> w.dropLast(1)
            else -> w
        }
    }
}

/** "1/2 cup" -> 0.5, "1 1/2 cups" -> 1.5, "2 large" -> 2.0, "½" -> 0.5, null when the text doesn't start with a number. */
fun leadingAmount(text: String): Double? {
    val t = text.trim()
    Regex("""^(\d+)/(\d+)""").find(t)?.let { m ->
        return m.groupValues[1].toDouble() / m.groupValues[2].toDouble().coerceAtLeast(1.0)
    }
    Regex("""^(\d+(?:\.\d+)?)(?:\s+(\d+)/(\d+)(?!\d))?""").find(t)?.let { m ->
        val g = m.groupValues
        return g[1].toDouble() + if (g[2].isNotEmpty()) g[2].toDouble() / g[3].toDouble().coerceAtLeast(1.0) else 0.0
    }
    return when {
        t.startsWith("½") -> 0.5
        t.startsWith("¼") -> 0.25
        t.startsWith("¾") -> 0.75
        t.startsWith("⅓") -> 1 / 3.0
        else -> null
    }
}
