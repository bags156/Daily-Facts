package io.github.bags156.dailyfacts.food

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Which web search service a key belongs to. Tavily keys start with "tvly-". */
enum class SearchProvider(val label: String, val signup: String) {
    Tavily("Tavily", "https://app.tavily.com"),
    Brave("Brave Search", "https://api-dashboard.search.brave.com");

    companion object {
        fun forKey(key: String): SearchProvider = if (key.trim().startsWith("tvly-")) Tavily else Brave
    }
}

data class WebHit(val title: String, val url: String, val snippet: String, val pageText: String? = null)

/** A page rendered like a browser would (scripts run), for menus that are built in the browser. */
data class RenderedPage(val url: String, val title: String, val text: String)

/** What looking for a dish turned up. */
data class MenuFind(
    /** The menu the dish is on, or the best menu found. */
    val page: MenuPage?,
    /** The dish, when it was found. */
    val match: MenuItem?,
    /** Other dishes that match what was typed. */
    val others: List<MenuItem> = emptyList(),
    val note: String? = null,
)

/**
 * Finding a restaurant's menu and a dish on it. Pages are read with plain HTTP first; when a page builds
 * its menu with scripts (many ordering sites do), [render] opens it in an off-screen browser on the phone.
 * Searching needs a key for a web search service; reading a page you shared doesn't.
 */
object MenuSearch {
    private val MENU_HOSTS = listOf("toasttab", "clover", "square.site", "squareup", "popmenu", "bentobox", "menufy", "chownow", "olo.com", "spoton", "slicelife", "menu")
    private val SKIP_HOSTS = listOf("facebook.", "instagram.", "tiktok.", "twitter.", "x.com", "youtube.", "pinterest.", "linkedin.", "wikipedia.")

    /* ---------- search services ---------- */

    fun webSearch(key: String, query: String): List<WebHit> = when (SearchProvider.forKey(key)) {
        SearchProvider.Tavily -> tavily(key.trim(), query)
        SearchProvider.Brave -> brave(key.trim(), query)
    }

    /** Tavily: 1 credit per basic search; asks for each result's page text so script-built menus come back readable. */
    fun tavily(key: String, query: String): List<WebHit> {
        val body = JSONObject()
            .put("query", query)
            .put("max_results", 6)
            .put("search_depth", "basic")
            .put("include_raw_content", "text")
            .put("country", "united states")
        val r = Web.postJson("https://api.tavily.com/search", body.toString(), mapOf("Authorization" to "Bearer $key"))
        val arr = JSONObject(r.body).optJSONArray("results") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            WebHit(o.optString("title"), o.optString("url"), o.optString("content"), o.optString("raw_content").takeIf { it.isNotBlank() && it != "null" })
        }.filter { it.url.startsWith("http") }
    }

    /** Brave Search: snippets only, so menu pages are then read directly. */
    fun brave(key: String, query: String): List<WebHit> {
        val url = "https://api.search.brave.com/res/v1/web/search?q=${Web.encode(query)}&count=10&country=us&search_lang=en&extra_snippets=true"
        val r = Web.get(url, mapOf("X-Subscription-Token" to key, "Accept" to "application/json"), timeoutMs = 20_000)
        val arr = JSONObject(r.body).optJSONObject("web")?.optJSONArray("results") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val extra = o.optJSONArray("extra_snippets")?.let { a -> (0 until a.length()).joinToString("\n") { a.optString(it) } }.orEmpty()
            WebHit(MenuParser.decode(stripB(o.optString("title"))), o.optString("url"), MenuParser.decode(stripB(o.optString("description") + "\n" + extra)))
        }.filter { it.url.startsWith("http") }
    }

    private fun stripB(s: String) = s.replace(Regex("""</?strong>"""), "")

    /* ---------- reading a page ---------- */

    /** Links on a restaurant's home page that lead to its menu or online ordering. */
    fun menuLinks(html: String, base: String): List<String> {
        val out = LinkedHashSet<String>()
        Regex("""<a\b[^>]*href\s*=\s*["']([^"'#]+)["'][^>]*>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).findAll(html).forEach { m ->
            val href = MenuParser.decode(m.groupValues[1].trim())
            val label = MenuParser.htmlToText(m.groupValues[2]).lowercase(Locale.US)
            val h = href.lowercase(Locale.US)
            val menuish = "menu" in label || "order" in label || "menu" in h || MENU_HOSTS.any { it in h }
            if (!menuish || h.startsWith("mailto:") || h.startsWith("tel:") || h.endsWith(".jpg") || h.endsWith(".png")) return@forEach
            runCatching { Web.resolve(base, href) }.getOrNull()?.takeIf { it.startsWith("http") }?.let { u -> if (u != base) out += u }
        }
        // Ordering sites first, then PDFs last (can't be read here).
        return out.sortedBy { u -> when { MENU_HOSTS.take(8).any { it in u } -> 0; u.endsWith(".pdf") -> 3; "menu" in u.lowercase(Locale.US) -> 1; else -> 2 } }
            .filterNot { it.lowercase(Locale.US).endsWith(".pdf") }
    }

    /**
     * A menu from a web address: plain HTTP, then the page's own "Menu" or "Order" link, then (when the menu
     * is built by scripts) the page rendered like a browser.
     */
    suspend fun readMenu(url: String, render: (suspend (String) -> RenderedPage?)?, status: (String) -> Unit = {}): MenuPage {
        var best: MenuPage? = null
        fun consider(p: MenuPage?) {
            if (p != null && (best == null || p.items.size > best!!.items.size || (best!!.items.isEmpty() && p.text.length > best!!.text.length))) {
                best = p.copy(title = p.title.ifBlank { best?.title.orEmpty() })
            }
        }
        status("Reading ${host(url)}…")
        val first = runCatching { Web.get(url) }.getOrNull()
        first?.let { consider(MenuParser.parse(it.body, it.url)) }
        if ((best?.items?.size ?: 0) >= 4) return best!!
        val links = first?.let { menuLinks(it.body, it.url) }.orEmpty()
        for (link in links.take(2)) {
            status("Opening the menu on ${host(link)}…")
            runCatching { Web.get(link) }.getOrNull()?.let { r -> consider(MenuParser.parse(r.body, r.url).let { p -> p.copy(title = p.title.ifBlank { best?.title.orEmpty() }) }) }
            if ((best?.items?.size ?: 0) >= 4) return best!!
        }
        if (render != null) {
            val target = links.firstOrNull { l -> MENU_HOSTS.any { it in l } } ?: url
            status("Opening ${host(target)} like a browser would…")
            render(target)?.let { r -> consider(MenuParser.fromText(r.text, r.url, MenuParser.cleanTitle(r.title).ifBlank { best?.title.orEmpty() })) }
        }
        val b = best ?: return MenuPage(url, nameFromUrl(url), emptyList(), "", blocked = first == null)
        return if (isBlocked(b)) b.copy(title = nameFromUrl(url), blocked = true) else b
    }

    private val BLOCK_TITLES = listOf("just a moment", "attention required", "access denied", "are you a robot", "security check", "forbidden", "request blocked", "verify you are human")
    private val BLOCK_TEXT = listOf("verify you are human", "verifying you are human", "enable javascript and cookies", "checking your browser", "unusual traffic", "needs to review the security of your connection")

    /** A bot check or block page rather than the restaurant's page. */
    fun isBlocked(p: MenuPage): Boolean = p.items.isEmpty() &&
        (BLOCK_TITLES.any { p.title.contains(it, true) } || (p.text.length < 2000 && BLOCK_TEXT.any { p.text.contains(it, true) }))

    /**
     * A restaurant's name from its menu link, for searching when the page itself can't be read:
     * order.toasttab.com/online/wrights-bbq-new-location-208-ne-3rd-st -> "Wrights BBQ".
     */
    fun nameFromUrl(url: String): String {
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return url
        val h = uri.host.orEmpty().removePrefix("www.").removePrefix("order.")
        val segs = uri.path.orEmpty().split('/').filter { it.isNotBlank() }
        val slug = segs.firstOrNull { it.count { c -> c == '-' } >= 1 && it !in setOf("online", "local", "order", "menu", "v3") }
        if (slug != null && listOf("toasttab", "clover", "square", "chownow", "menufy", "slicelife", "olo").any { it in h }) {
            val stop = setOf("new", "location", "existing", "exisiting", "store", "llc", "inc")
            val words = slug.split('-').takeWhile { w -> w.isNotBlank() && w !in stop && w.none { it.isDigit() } }
            if (words.isNotEmpty()) return titleCase(words.joinToString(" "))
        }
        return h.substringBeforeLast('.').substringAfterLast('.').ifBlank { h }
    }

    /** Tavily's page reader, for pages that turn the phone away: 1 credit per 5 pages. */
    fun tavilyExtract(key: String, url: String): String? {
        val body = JSONObject().put("urls", JSONArray().put(url)).put("extract_depth", "basic").put("format", "text")
        val r = Web.postJson("https://api.tavily.com/extract", body.toString(), mapOf("Authorization" to "Bearer $key"), timeoutMs = 45_000)
        val arr = JSONObject(r.body).optJSONArray("results") ?: return null
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("raw_content") }.firstOrNull { it.isNotBlank() && it != "null" }
    }

    /** The dish on a page: by name among its dishes, else the words after its name in the page's text. */
    fun dishOn(page: MenuPage, dish: String): MenuFind {
        if (dish.isBlank()) return MenuFind(page, null)
        val found = MenuMatch.best(page.items, dish)
        if (found.isNotEmpty()) return MenuFind(page, found.first(), found.drop(1).take(4))
        MenuMatch.around(page.text, dish)?.let { desc ->
            return MenuFind(page, MenuItem(titleCase(dish), desc))
        }
        return MenuFind(page, null)
    }

    /**
     * Search the web for [place]'s menu and [dish] on it. The search service's page text and snippets are
     * checked first; then the likeliest menu pages are read directly.
     */
    suspend fun find(
        key: String,
        place: RestaurantQuery,
        render: (suspend (String) -> RenderedPage?)?,
        status: (String) -> Unit = {},
    ): MenuFind {
        val provider = SearchProvider.forKey(key)
        status("Searching ${provider.label} for ${titleCase(place.placeName)}'s menu…")
        val query = listOf(place.placeName, place.city, "menu", place.dish).filter { it.isNotBlank() }.joinToString(" ")
        val hits = webSearch(key, query).filterNot { h -> SKIP_HOSTS.any { it in h.url } }
        if (hits.isEmpty()) return MenuFind(null, null, note = "The search found nothing for \"$query\".")

        val nameKey = MenuMatch.compact(place.placeName).take(8)
        fun rank(h: WebHit): Int = when {
            MENU_HOSTS.take(8).any { it in h.url } && MenuMatch.compact(h.url + h.title).contains(nameKey) -> 0
            MenuMatch.compact(host(h.url)).contains(nameKey.take(6)) -> 1
            "menu" in h.url.lowercase(Locale.US) || "menu" in h.title.lowercase(Locale.US) -> 2
            MENU_HOSTS.any { it in h.url } || listOf("doordash", "ubereats", "grubhub", "yelp", "tripadvisor").any { it in h.url } -> 3
            else -> 4
        }
        val ordered = hits.sortedBy { rank(it) }

        // 1) What the search service already returned.
        var fallback: MenuFind? = null
        for (h in ordered) {
            val text = listOfNotNull(h.pageText, h.snippet).joinToString("\n")
            val page = MenuParser.fromText(text, h.url, MenuParser.cleanTitle(h.title))
            val f = dishOn(page, place.dish)
            if (f.match != null && f.match.description.isNotBlank()) return f
            if (f.match != null && fallback?.match == null) fallback = f
            if (fallback == null && page.items.size >= 4) fallback = f
        }
        // 2) Read the likeliest menu pages.
        for ((i, h) in ordered.filter { rank(it) <= 3 }.take(3).withIndex()) {
            val page = readMenu(h.url, if (i == 0) render else null, status)
            val f = dishOn(page, place.dish)
            if (f.match != null && f.match.description.isNotBlank()) return f
            if (f.match != null && fallback?.match == null) fallback = f
            if ((fallback == null || (fallback.match == null && (fallback.page?.items?.size ?: 0) < page.items.size)) && page.items.isNotEmpty()) fallback = f
        }
        return fallback ?: MenuFind(null, null, note = "Couldn't find ${titleCase(place.placeName)}'s menu in the search results.")
    }

    fun host(url: String): String = runCatching { java.net.URI(url).host.removePrefix("www.") }.getOrNull() ?: url

    fun titleCase(s: String): String = s.trim().split(Regex("""\s+""")).joinToString(" ") { w ->
        if (w.length <= 3 && w.all { it.isLetter() } && w.lowercase(Locale.US) in setOf("bbq", "ar", "tx", "ok", "mo", "ny", "la")) w.uppercase(Locale.US)
        else w.replaceFirstChar { it.titlecase(Locale.US) }
    }
}
