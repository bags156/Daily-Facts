package io.github.bags156.dailyfacts.food

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.text.Normalizer
import java.util.Locale

/** One dish on a restaurant menu. */
data class MenuItem(
    val name: String,
    val description: String = "",
    val price: String? = null,
    val section: String? = null,
    /** Calories the restaurant lists for it, when it does. */
    val kcal: Int? = null,
)

/** What was read from a menu page: the restaurant's name, its dishes, and the page's text. */
data class MenuPage(
    val url: String,
    val title: String,
    val items: List<MenuItem>,
    val text: String,
    /** The site showed a bot check ("Just a moment...") instead of its page. */
    val blocked: Boolean = false,
) {
    val host: String get() = runCatching { java.net.URI(url).host.removePrefix("www.") }.getOrNull() ?: url
}

/**
 * Reads dishes from a restaurant's web page. Three sources, best first: schema.org menu data, the JSON
 * that ordering sites (Toast, Square and others) put in the page for their own scripts, and the visible
 * text, where a dish is a short name line followed by a description and a price.
 */
object MenuParser {
    fun parse(html: String, url: String): MenuPage {
        val title = pageTitle(html)
        val scripts = scripts(html)
        val fromJson = scripts.flatMap { itemsFromScript(it) }
        val text = htmlToText(html)
        val fromText = itemsFromText(text)
        return MenuPage(url, title, merge(fromJson, fromText), text)
    }

    /** For text that's already been taken out of a page (a rendered page, a search result). */
    fun fromText(text: String, url: String, title: String): MenuPage =
        MenuPage(url, title, itemsFromText(text), text)

    /** Fills in descriptions and prices from the text when the page's data left them out. */
    fun merge(primary: List<MenuItem>, secondary: List<MenuItem>): List<MenuItem> {
        val out = LinkedHashMap<String, MenuItem>()
        for (it in primary + secondary) {
            val k = MenuMatch.compact(it.name)
            if (k.length < 2) continue
            val had = out[k]
            out[k] = if (had == null) it else had.copy(
                description = had.description.ifBlank { it.description },
                price = had.price ?: it.price,
                section = had.section ?: it.section,
                kcal = had.kcal ?: it.kcal,
            )
        }
        return out.values.toList()
    }

    /* ---------- the page's title ---------- */

    fun pageTitle(html: String): String {
        fun meta(prop: String): String? =
            Regex("""<meta[^>]+(?:property|name)\s*=\s*["']$prop["'][^>]*>""", RegexOption.IGNORE_CASE).find(html)?.value?.let { tag ->
                Regex("""content\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(1)
            }?.let { decode(it).trim() }?.takeIf { it.isNotBlank() }
        val t = meta("og:site_name") ?: meta("og:title")
            ?: Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(html)?.groupValues?.get(1)?.let { decode(it).trim() }
        return cleanTitle(t.orEmpty())
    }

    /** "Wrights BBQ - Bentonville | Order Online | Toast" -> "Wrights BBQ - Bentonville". */
    fun cleanTitle(t: String): String {
        val parts = t.split(" | ", " – ", " — ").map { it.trim() }.filter { it.isNotBlank() }
        val keep = parts.filterNot { p -> TITLE_NOISE.any { p.lowercase(Locale.US).contains(it) } }
        return (keep.firstOrNull() ?: parts.firstOrNull() ?: "").take(80)
    }

    private val TITLE_NOISE = listOf("order online", "toast", "menu", "doordash", "grubhub", "uber eats", "home", "official site", "online ordering")

    /* ---------- page data ---------- */

    private val SCRIPT = Regex("""<script\b([^>]*)>(.*?)</script>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    private fun scripts(html: String): List<String> = SCRIPT.findAll(html).map { it.groupValues[2] }
        .filter { it.length in 40..6_000_000 && ("description" in it || "MenuItem" in it) }
        .toList()

    /** Any JSON in a script (a whole JSON document, or `window.__STATE__ = {...}`), searched for dishes. */
    fun itemsFromScript(script: String): List<MenuItem> {
        val out = ArrayList<MenuItem>()
        val s = script.trim()
        val starts = buildList {
            if (s.startsWith("{") || s.startsWith("[")) add(0)
            Regex("""=\s*(?:JSON\.parse\()?[{\[]""").findAll(s).take(20).forEach { add(it.range.last) }
        }
        for (start in starts.distinct()) {
            val value = runCatching { JSONTokener(s.substring(start)).nextValue() }.getOrNull() ?: continue
            walk(value, null, out, 0)
        }
        // JSON.parse("...escaped...") holds a string of JSON
        Regex("""JSON\.parse\(\s*(["'])(.*?)\1\s*\)""", RegexOption.DOT_MATCHES_ALL).findAll(s).take(5).forEach { m ->
            val inner = runCatching { JSONTokener("\"" + m.groupValues[2].replace("\\'", "'") + "\"").nextValue() as? String }.getOrNull()
            inner?.let { runCatching { JSONTokener(it).nextValue() }.getOrNull() }?.let { walk(it, null, out, 0) }
        }
        return out
    }

    private fun walk(v: Any?, section: String?, out: MutableList<MenuItem>, depth: Int) {
        if (depth > 40 || out.size > 2000) return
        when (v) {
            is JSONArray -> for (i in 0 until v.length()) walk(v.opt(i), section, out, depth + 1)
            is JSONObject -> {
                val item = asItem(v, section)
                if (item != null) out += item
                // A named object holding a list of dishes is a section ("Sandwiches").
                val name = v.optString("name").takeIf { it.isNotBlank() && it.length <= 60 }
                val isSection = item == null && name != null && v.keys().asSequence().any { k -> v.opt(k) is JSONArray }
                val next = if (isSection) name else section
                for (k in v.keys()) {
                    val c = v.opt(k)
                    if (c is JSONObject || c is JSONArray) walk(c, next, out, depth + 1)
                }
            }
        }
    }

    private val PRICE_KEYS = listOf("price", "prices", "basePrice", "displayPrice", "unitPrice", "priceString", "offers", "price_money", "priceMoney")

    private fun asItem(o: JSONObject, section: String?): MenuItem? {
        val name = o.optString("name").trim()
        if (name.length !in 2..80 || name.startsWith("http")) return null
        val type = (o.optString("@type") + " " + o.optString("__typename") + " " + o.optString("type")).lowercase(Locale.US)
        val desc = o.optString("description").ifBlank { o.optString("desc") }.trim()
            .takeUnless { it.lowercase(Locale.US) in setOf("none", "null", "n/a", "undefined") }.orEmpty()
        val hasPrice = PRICE_KEYS.any { o.has(it) }
        val looksLikeDish = "menuitem" in type || (type.contains("item") && !type.contains("modifier")) || (hasPrice && desc.isNotBlank())
        if (!looksLikeDish) return null
        if ("menusection" in type || "restaurant" in type) return null
        return MenuItem(decode(name), decode(stripTags(desc)).take(500), priceOf(o), section, caloriesOf(o) ?: MenuMatch.calories(desc))
    }

    /** schema.org "nutrition": {"calories": "850 calories"}, or a plain "calories" field. */
    private fun caloriesOf(o: JSONObject): Int? {
        val n = o.opt("nutrition")
        val v = (n as? JSONObject)?.opt("calories") ?: o.opt("calories") ?: o.opt("kcal")
        return when (v) {
            is Number -> v.toInt()
            is String -> Regex("""\d{1,4}""").find(v.replace(",", ""))?.value?.toIntOrNull()
            else -> null
        }?.takeIf { it in 1..4000 }
    }

    private fun priceOf(o: JSONObject): String? {
        for (k in PRICE_KEYS) {
            val p = o.opt(k) ?: continue
            when (p) {
                is Number -> return money(p.toDouble())
                is String -> p.trim().takeIf { it.isNotBlank() }?.let { s -> return if (s.startsWith("$")) s else s.toDoubleOrNull()?.let { money(it) } ?: s }
                is JSONObject -> priceOf(p)?.let { return it } ?: p.optDouble("amount", Double.NaN).takeIf { !it.isNaN() }?.let { return money(it / 100.0) }
                is JSONArray -> (p.opt(0) as? JSONObject)?.let { priceOf(it) }?.let { return it }
            }
        }
        return null
    }

    private fun money(d: Double): String? = if (d > 0 && d < 500) String.format(Locale.US, "$%.2f", d) else null

    /* ---------- visible text ---------- */

    private val DROP_BLOCKS = Regex("""<(script|style|noscript|svg|template|head)\b.*?</\1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val BREAKS = Regex("""<\s*(br|/p|/div|/li|/h[1-6]|/tr|/section|/article|/header|/footer|/button|/a|/span|li|p|div|h[1-6]|tr)\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val TAG = Regex("""<[^>]+>""")

    fun htmlToText(html: String): String {
        val noBlocks = DROP_BLOCKS.replace(html, " ")
        val lined = BREAKS.replace(noBlocks, "\n")
        return decode(TAG.replace(lined, " "))
            .lines().map { it.replace(Regex("""[ \t ]+"""), " ").trim() }
            .filter { it.isNotBlank() }
            .joinToString("\n")
    }

    private fun stripTags(s: String): String = TAG.replace(s, " ").replace(Regex("""\s+"""), " ").trim()

    private val PRICE = Regex("""\$\s?\d{1,3}(?:,\d{3})?(?:\.\d{2})?""")
    private val PRICE_ONLY = Regex("""^(?:from\s+)?\$\s?\d{1,3}(?:\.\d{2})?\+?(?:\s*(?:out of stock|sold out|each|ea|/\s*\w+))?$""", RegexOption.IGNORE_CASE)
    private val BULLET = Regex("""^[-•*·#>|]+\s*""")
    private val NOISE = setOf(
        "add", "add to cart", "add to order", "order", "order now", "order online", "out of stock", "sold out", "popular", "featured items",
        "menu", "full menu", "view menu", "quantity", "customize", "required", "optional", "choose", "select", "close", "back", "search",
        "skip to main content", "home", "hours", "directions", "call", "gift cards", "sign in", "log in", "cart", "checkout", "pickup", "delivery",
        "most ordered", "picked for you", "new", "spicy", "vegetarian", "gluten free",
    )

    /** Lines of text to dishes: a name line (price on it or just after), then an optional description. */
    fun itemsFromText(text: String): List<MenuItem> {
        val lines = text.lines()
            .map { BULLET.replace(it.trim(), "").replace("**", "").replace("__", "").trim() }
            .filter { it.isNotBlank() }
        val out = ArrayList<MenuItem>()
        var section: String? = null
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val inline = Regex("""^(.{2,70}?)\s*(\$\s?\d{1,3}(?:\.\d{2})?)(.*)$""").find(line)
            when {
                isSection(line) -> section = line.trim().trimEnd(':')
                inline != null && isName(inline.groupValues[1]) && inline.groupValues[3].trim().let { it.isEmpty() || it.length < 20 } -> {
                    // "Woo Pig $13.00" then the description, or the description first and then the name? Toast puts it after.
                    val next = lines.getOrNull(i + 1)
                    val desc = next?.takeIf { isDescription(it) }
                    out += MenuItem(inline.groupValues[1].trim(), desc.orEmpty(), inline.groupValues[2].replace(" ", ""), section, MenuMatch.calories(line + " " + desc.orEmpty()))
                    if (desc != null) i++
                }
                isName(line) -> {
                    val next = lines.getOrNull(i + 1)
                    val after = lines.getOrNull(i + 2)
                    when {
                        next != null && PRICE_ONLY.matches(next) -> {
                            val desc = after?.takeIf { isDescription(it) && lines.getOrNull(i + 3)?.let { n -> !PRICE_ONLY.matches(n) } != false }
                            out += MenuItem(line, desc.orEmpty(), PRICE.find(next)?.value, section, MenuMatch.calories(next + " " + desc.orEmpty()))
                            i += if (desc != null) 2 else 1
                        }
                        next != null && isDescription(next) && after != null && PRICE_ONLY.matches(after) -> {
                            out += MenuItem(line, next, PRICE.find(after)?.value, section, MenuMatch.calories(next + " " + after))
                            i += 2
                        }
                        next != null && isDescription(next) && PRICE.find(next)?.let { it.range.last >= next.length - 12 } == true -> {
                            out += MenuItem(line, next.substring(0, PRICE.find(next)!!.range.first).trim().trimEnd('.', ',', '-', '–').trim(), PRICE.find(next)?.value, section, MenuMatch.calories(next))
                            i++
                        }
                    }
                }
            }
            i++
        }
        return merge(out, emptyList())
    }

    private fun words(s: String) = s.split(' ').filter { it.isNotBlank() }

    private fun isSection(line: String): Boolean {
        val t = line.trim().trimEnd(':')
        val letters = t.filter { it.isLetter() }
        return letters.length >= 3 && t.length <= 40 && letters.all { it.isUpperCase() } && PRICE.find(t) == null && t.lowercase(Locale.US) !in NOISE
    }

    fun isName(line: String): Boolean {
        val t = line.trim()
        if (t.length !in 2..60 || t.lowercase(Locale.US).trimEnd('.', '!') in NOISE) return false
        if (t.endsWith(".") || t.endsWith(",") || t.endsWith(":")) return false
        if (PRICE.containsMatchIn(t) || t.startsWith("(")) return false
        if (!t.first().isLetterOrDigit() || t.first().isLowerCase()) return false
        val w = words(t)
        if (w.size > 8) return false
        if (t.count { it.isLetter() } < t.length / 2) return false
        if (Regex("""\d{1,2}:\d{2}|\b(am|pm)\b|\d{3}\)?[ -.]\d{3}|@|https?:""", RegexOption.IGNORE_CASE).containsMatchIn(t)) return false
        return true
    }

    private fun isDescription(line: String): Boolean {
        val t = line.trim()
        if (t.length !in 8..600 || PRICE_ONLY.matches(t)) return false
        if (t.lowercase(Locale.US) in NOISE) return false
        val w = words(t)
        return w.size >= 2 && (t.contains(',') || t.endsWith('.') || w.size >= 4 || t.any { it.isLowerCase() })
    }

    /* ---------- entities ---------- */

    private val ENTITIES = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "rsquo" to "’", "lsquo" to "‘",
        "rdquo" to "”", "ldquo" to "“", "ndash" to "–", "mdash" to "—", "hellip" to "…", "eacute" to "é", "ntilde" to "ñ", "reg" to "®",
        "trade" to "™", "copy" to "©", "frac12" to "½", "frac14" to "¼", "frac34" to "¾", "deg" to "°", "middot" to "·", "bull" to "•",
    )

    fun decode(s: String): String = Regex("""&(#x[0-9a-fA-F]+|#\d+|[a-zA-Z]+\d*);""").replace(s) { m ->
        val e = m.groupValues[1]
        when {
            e.startsWith("#x") || e.startsWith("#X") -> e.drop(2).toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: m.value
            e.startsWith("#") -> e.drop(1).toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value
            else -> ENTITIES[e] ?: m.value
        }
    }
}

/** Finds a dish on a menu from however you wrote it: "woopig" finds "Woo Pig", "brisket sandwhich" finds "Brisket Sandwich". */
object MenuMatch {
    fun compact(s: String): String =
        Normalizer.normalize(s.lowercase(Locale.US), Normalizer.Form.NFD).replace(Regex("""\p{M}+"""), "").replace(Regex("""[^a-z0-9]"""), "")

    private fun wordSet(s: String): Set<String> =
        Normalizer.normalize(s.lowercase(Locale.US), Normalizer.Form.NFD).replace(Regex("""\p{M}+"""), "")
            .split(Regex("""[^a-z0-9]+""")).filter { it.length > 1 && it !in SKIP }.map { FoodDb.stem(it) }.toSet()

    private val SKIP = setOf("the", "a", "an", "of", "with", "and", "our", "my", "some")

    fun score(name: String, dish: String): Double {
        val a = compact(name)
        val b = compact(dish)
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        var s = 0.0
        if (b.length >= 4 && a.contains(b)) s = maxOf(s, 0.75 + 0.2 * b.length / a.length)
        if (a.length >= 4 && b.contains(a)) s = maxOf(s, 0.7 + 0.2 * a.length / b.length)
        val wa = wordSet(name)
        val wb = wordSet(dish)
        if (wa.isNotEmpty() && wb.isNotEmpty()) {
            val j = (wa intersect wb).size.toDouble() / (wa union wb).size
            if (j > 0) s = maxOf(s, 0.45 + 0.45 * j)
        }
        val sim = 1.0 - levenshtein(a, b).toDouble() / maxOf(a.length, b.length)
        if (sim >= 0.7) s = maxOf(s, sim * 0.92)
        return s
    }

    /** Dishes that match, best first. */
    fun best(items: List<MenuItem>, dish: String, min: Double = 0.6): List<MenuItem> =
        items.map { it to score(it.name, dish) }.filter { it.second >= min }.sortedByDescending { it.second }.map { it.first }

    /**
     * The words after a dish's name in free text, for pages whose dishes couldn't be listed:
     * "...Woo Pig $13.00 Pulled Pork Topped with ... Served with Choice of One Side - Pumba..." -> the description.
     */
    fun around(text: String, dish: String): String? {
        val target = compact(dish)
        if (target.length < 3) return null
        // Compact letters of the text, each remembering where it came from ("ñ" -> "n" at the ñ).
        val sb = StringBuilder()
        val map = ArrayList<Int>()
        text.forEachIndexed { i, ch ->
            val n = if (ch.code < 128) ch.lowercaseChar().toString() else compact(ch.toString())
            n.forEach { c -> if (c in 'a'..'z' || c in '0'..'9') { sb.append(c); map += i } }
        }
        val at = sb.indexOf(target)
        if (at < 0) return null
        var rest = text.substring(map[at + target.length - 1] + 1)
        rest = rest.trimStart(' ', '\n', '-', '–', ':', '$', '•').replace(Regex("""^\d{1,3}(?:\.\d{2})?\s*(out of stock|sold out)?""", RegexOption.IGNORE_CASE), "").trim()
        val lines = rest.lines().map { it.trim() }.filter { it.isNotBlank() }
        val desc = lines.firstOrNull { l -> !Regex("""^\$?\d""").containsMatchIn(l) } ?: return null
        val cut = desc.split(Regex("""\s+[-–•]\s+|\$\d""")).first().trim()
        return cut.takeIf { it.length >= 8 && it.split(' ').size >= 2 }?.take(400)
    }

    private val CAL = Regex("""(?<![\d.$])(\d{1,2},\d{3}|\d{2,4})\s*(?:-\s*\d{2,4}\s*)?(?:cal\b|cals\b|calories\b|kcal\b)""", RegexOption.IGNORE_CASE)

    /** "Woo Pig 850 Cal" -> 850. A range ("650-900 cal") gives its first number. */
    fun calories(text: String): Int? = CAL.find(text)?.groupValues?.get(1)?.replace(",", "")?.toIntOrNull()?.takeIf { it in 10..4000 }

    /**
     * Calories listed right after a dish's name in a page's text, before the next dish starts:
     * "Woo Pig $13.00 · 850 Cal · Pulled pork..." -> 850.
     */
    fun listedCalories(text: String, dish: String): Int? {
        val target = compact(dish)
        if (target.length < 3) return null
        val sb = StringBuilder()
        val map = ArrayList<Int>()
        text.forEachIndexed { i, ch ->
            val n = if (ch.code < 128) ch.lowercaseChar().toString() else compact(ch.toString())
            n.forEach { c -> if (c in 'a'..'z' || c in '0'..'9') { sb.append(c); map += i } }
        }
        var from = 0
        while (true) {
            val at = sb.indexOf(target, from)
            if (at < 0) return null
            val start = map[at + target.length - 1] + 1
            // The dish's own lines: up to the third line break or 300 characters.
            var end = start
            var breaks = 0
            while (end < text.length && end - start < 300) {
                if (text[end] == '\n' && ++breaks >= 3) break
                end++
            }
            calories(text.substring(start, end))?.let { return it }
            from = at + target.length
        }
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length]
    }
}

/** "went to wrights bbq in bentonville ar and got the woopig" -> dish "woopig", place "wrights bbq in bentonville ar". */
data class RestaurantQuery(val dish: String, val place: String) {
    /** "wrights bbq" from "wrights bbq in bentonville ar". */
    val placeName: String get() = place.split(Regex("""\s+in\s+|,\s*""")).first().trim()

    /** "bentonville ar", or "" when no city was given. */
    val city: String get() = place.substringAfter(placeName, "").trim().removePrefix(",").trim().removePrefix("in ").trim()

    companion object {
        private val VERB = "(?:got|had|ordered|ate|grabbed|tried|picked up|split)"
        private val ARTICLE = "(?:(?:the|a|an|some|their|one|two|2)\\s+)?"
        private val NOT_PLACES = setOf(
            "home", "work", "the office", "office", "my desk", "school", "church", "the gym", "gym", "night", "noon", "lunch", "dinner",
            "breakfast", "brunch", "a party", "the party", "a friend's", "my mom's", "my parents", "the store", "the grocery store", "bedtime", "once",
            "last night", "yesterday", "this morning", "earlier", "leftovers", "the fridge", "the freezer", "a can", "the can", "scratch", "concentrate",
        )

        fun parse(text: String): RestaurantQuery? {
            val t = text.trim().trimEnd('.', '!', '?').replace(Regex("""\s+"""), " ")
            val l = t.lowercase(Locale.US)
            // "went to X and got the Y", "I'm at X, had the Y"
            Regex("""\b(?:went|go|was|were|stopped|ate|eating|i'm|im|we're)\s*(?:to|at|by|in)?\s+(.+?)(?:,|\s+and)\s+(?:i\s+|we\s+)?$VERB\s+$ARTICLE(.+)""").find(l)
                ?.let { m -> build(t, m.groups[2]!!.range, m.groups[1]!!.range) }?.let { return it }
            // "got the Y at X", "Y from X"
            Regex("""^(?:i\s+|we\s+)?(?:$VERB\s+)?$ARTICLE(.+?)\s+(?:at|from)\s+(.+)$""").find(l)
                ?.let { m -> build(t, m.groups[1]!!.range, m.groups[2]!!.range) }?.let { return it }
            return null
        }

        private fun build(t: String, dishRange: IntRange, placeRange: IntRange): RestaurantQuery? {
            val dish = t.substring(dishRange.first, dishRange.last + 1).trim().trim(',', '.')
            val place = t.substring(placeRange.first, placeRange.last + 1).trim().trim(',', '.').removePrefix("the ").removePrefix("The ")
            if (dish.isBlank() || place.isBlank() || dish.length > 80 || place.length > 80) return null
            if (place.lowercase(Locale.US) in NOT_PLACES || place.lowercase(Locale.US).startsWith("my ")) return null
            return RestaurantQuery(dish, place)
        }
    }
}
