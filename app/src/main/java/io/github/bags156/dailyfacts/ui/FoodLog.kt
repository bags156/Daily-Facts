package io.github.bags156.dailyfacts.ui

import android.content.Context
import io.github.bags156.dailyfacts.ai.AppScope
import io.github.bags156.dailyfacts.ai.Diag
import io.github.bags156.dailyfacts.food.BarcodeResult
import io.github.bags156.dailyfacts.food.Barcodes
import io.github.bags156.dailyfacts.food.DishEstimate
import io.github.bags156.dailyfacts.food.DishParts
import io.github.bags156.dailyfacts.food.Dishes
import io.github.bags156.dailyfacts.food.Lookup
import io.github.bags156.dailyfacts.food.LookupResult
import io.github.bags156.dailyfacts.food.MenuFind
import io.github.bags156.dailyfacts.food.MenuItem
import io.github.bags156.dailyfacts.food.MenuPage
import io.github.bags156.dailyfacts.food.MenuParser
import io.github.bags156.dailyfacts.food.MenuSearch
import io.github.bags156.dailyfacts.food.PageRenderer
import io.github.bags156.dailyfacts.food.Product
import io.github.bags156.dailyfacts.food.RenderedPage
import io.github.bags156.dailyfacts.food.RestaurantQuery
import io.github.bags156.dailyfacts.food.SearchKey
import io.github.bags156.dailyfacts.food.Web
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the Log food card is showing. */
data class LogUi(
    val busy: String? = null,
    val error: String? = null,
    val result: LookupResult? = null,
    val scanned: Product? = null,
    val unknownCode: String? = null,
    /** The restaurant card, when open. */
    val menu: MenuUi? = null,
    /** A restaurant dish's estimate. */
    val dish: DishEstimate? = null,
)

/** The restaurant card: what was typed, and the menu that was read. */
data class MenuUi(
    val place: String = "",
    val dish: String = "",
    /** A menu that was read; its dishes are listed to pick from. */
    val page: MenuPage? = null,
    val note: String? = null,
    /** There's no search key, so the card offers the browser (and Settings) instead. */
    val needsKey: Boolean = false,
)

/**
 * The Log food card's work and results, kept outside the screen so a lookup keeps going (and its result
 * stays) when you scroll, switch tabs or turn the phone.
 */
object FoodLog {
    val ui = MutableStateFlow(LogUi())
    private var job: Job? = null

    val working: Boolean get() = job?.isActive == true

    /** Drops whatever is running, for a page shared in from the browser. */
    fun stop() {
        job?.cancel()
        job = null
    }

    fun lookUp(context: Context, text: String) {
        val t = text.trim()
        if (t.isEmpty() || working) return
        // "went to wrights bbq and got the woo pig": a restaurant dish.
        RestaurantQuery.parse(t)?.let { q ->
            restaurant(context, q.place, q.dish)
            return
        }
        val app = context.applicationContext
        ui.value = LogUi(busy = "Searching the food database…")
        job = AppScope.scope.launch {
            val r = runCatching { Lookup.run(app, t) { s -> ui.update { it.copy(busy = s) } } }
            ui.value = r.fold(
                onSuccess = { res ->
                    LogUi(
                        result = res.takeIf { it.items.isNotEmpty() },
                        error = when {
                            res.items.isEmpty() -> "Nothing in the food database matched \"$t\". Try simpler words (\"turkey sandwich\"), or enter the calories yourself."
                            res.missing.isNotEmpty() -> "Couldn't find: ${res.missing.joinToString(", ")}."
                            else -> null
                        },
                    )
                },
                onFailure = {
                    Diag.log("Lookup \"${t.take(40)}\" failed: ${it.message}")
                    LogUi(error = "The lookup failed (${it.message}). Try again, or enter the calories yourself.")
                },
            )
        }
    }

    fun barcode(raw: String) {
        if (working) return
        ui.value = LogUi(busy = "Looking up barcode…")
        job = AppScope.scope.launch {
            ui.value = when (val r = runCatching { Barcodes.lookup(raw) }.getOrElse { BarcodeResult.Offline(Barcodes.normalize(raw)) }) {
                is BarcodeResult.Found -> LogUi(scanned = r.product)
                is BarcodeResult.NotFound -> LogUi(
                    unknownCode = r.barcode,
                    error = "Barcode ${r.barcode} isn't in Open Food Facts yet. Enter it from the label once and it'll scan next time.",
                )
                is BarcodeResult.NoNutrition -> LogUi(
                    unknownCode = r.barcode,
                    error = "${r.name.ifBlank { "That product" }} has no nutrition facts in Open Food Facts. Enter them from the label once and it'll scan next time.",
                )
                is BarcodeResult.OnlineOff -> LogUi(
                    unknownCode = r.barcode,
                    error = "Barcode ${r.barcode} isn't saved on the phone, and online lookups are off in Settings. Enter it from the label.",
                )
                is BarcodeResult.Offline -> LogUi(
                    unknownCode = r.barcode,
                    error = "No connection to look up barcode ${r.barcode}. You can enter it from the label.",
                )
            }
        }
    }

    /* ---------- restaurants ---------- */

    private fun render(app: Context): suspend (String) -> RenderedPage? = { url -> PageRenderer.render(app, url) }

    private fun busy(s: String) = ui.update { it.copy(busy = s) }

    fun openRestaurant(place: String = "", dish: String = "") {
        if (working) return
        ui.value = LogUi(menu = MenuUi(place, dish))
    }

    /** Find [dish] at [place]: the food database for chains, then the web (with a search key). [place] can be a menu's web address. */
    fun restaurant(context: Context, place: String, dish: String) {
        val p = place.trim()
        val d = dish.trim()
        if (working) return
        if (p.isEmpty()) {
            ui.value = LogUi(menu = MenuUi(p, d), error = "Type the restaurant (and city), or paste its menu's web address.")
            return
        }
        Web.firstUrl(p)?.let { return readPage(context, it, d) }
        val app = context.applicationContext
        val q = RestaurantQuery(d, p)
        ui.value = LogUi(menu = MenuUi(p, d), busy = "Checking the food database…")
        job = AppScope.scope.launch {
            if (d.isNotBlank()) {
                runCatching { Dishes.chainMatch(app, q) }.getOrNull()?.let { r ->
                    ui.value = LogUi(result = r)
                    return@launch
                }
            }
            val key = SearchKey.key
            if (d.isBlank()) {
                ui.value = LogUi(menu = MenuUi(p, d, note = "Type what you had, too."))
                return@launch
            }
            // With a key, the search service; without one, the app searches and browses on the phone itself.
            val found = runCatching { withContext(Dispatchers.IO) { MenuSearch.find(key, q, render(app)) { s -> busy(s) } } }
            found.onFailure { e ->
                Diag.log("Menu search \"${p.take(30)}\" failed: ${e.message}")
                val code = (e as? Web.HttpError)?.code
                ui.value = LogUi(
                    menu = MenuUi(p, d),
                    error = when (code) {
                        401, 403 -> "The search service didn't accept the key in Settings. Check that it was pasted whole."
                        429, 432 -> "The search service says the key is out of searches for now."
                        else -> "The search didn't work (${e.message}). Check the connection, or share the menu page from your browser."
                    },
                )
            }
            // Nothing found by browsing: offer the manual ways in.
            found.getOrNull()?.takeIf { it.match == null && (it.page?.items?.isEmpty() ?: true) }?.let { f ->
                ui.value = LogUi(menu = MenuUi(p, d, needsKey = key == null, note = f.note ?: "Couldn't find ${MenuSearch.titleCase(q.placeName)}'s menu online."))
                return@launch
            }
            found.onSuccess { handleFind(app, it, p, d) }
        }
    }

    /** A menu page shared from the browser (or pasted). */
    fun readPage(context: Context, url: String, dish: String = "") {
        if (working) return
        val app = context.applicationContext
        ui.value = LogUi(menu = MenuUi(url, dish), busy = "Reading ${MenuSearch.host(url)}…")
        job = AppScope.scope.launch {
            var page = runCatching { withContext(Dispatchers.IO) { MenuSearch.readMenu(url, render(app)) { s -> busy(s) } } }
                .getOrElse { MenuPage(url, MenuSearch.nameFromUrl(url), emptyList(), "", blocked = true) }
            val key = SearchKey.key
            if (page.blocked && key != null) {
                // The site turned the phone away: read it through the search service, or search for the menu elsewhere.
                if (key.startsWith("tvly-")) {
                    busy("${page.host} turned the app away; reading it through Tavily…")
                    runCatching { withContext(Dispatchers.IO) { MenuSearch.tavilyExtract(key, url) } }.getOrNull()?.let { text ->
                        val p2 = MenuParser.fromText(text, url, page.title)
                        if (p2.items.isNotEmpty() || MenuSearch.dishOn(p2, dish).match != null) page = p2
                    }
                }
                if (page.blocked && dish.isNotBlank()) {
                    val q = RestaurantQuery(dish, page.title)
                    val found = runCatching { withContext(Dispatchers.IO) { MenuSearch.find(key, q, render(app)) { s -> busy(s) } } }.getOrNull()
                    if (found != null && (found.match != null || found.page?.items?.isNotEmpty() == true)) {
                        handleFind(app, found, page.title, dish)
                        return@launch
                    }
                }
            }
            if (page.blocked) {
                android.util.Log.i("DailyFacts", "menu: ${page.url} blocked; name from link \"${page.title}\"")
                ui.value = LogUi(
                    menu = MenuUi(
                        page.title, dish, needsKey = key == null,
                        note = "${page.host} only opens in a full browser, so the app couldn't read it. Share the menu from the restaurant's " +
                            "own website instead" + if (key == null) ", or add a search key in Settings to find it from here." else ".",
                    ),
                )
                return@launch
            }
            handleFind(app, withContext(Dispatchers.Default) { MenuSearch.dishOn(page, dish) }, page.title.ifBlank { page.host }, dish)
        }
    }

    private suspend fun handleFind(app: Context, f: MenuFind, place: String, dish: String) {
        val page = f.page
        android.util.Log.i("DailyFacts", "menu: ${page?.url} title=\"${page?.title}\" dishes=${page?.items?.size} text=${page?.text?.length} match=${f.match?.name}")
        val name = page?.title?.takeIf { it.isNotBlank() && !it.startsWith("http") } ?: MenuSearch.titleCase(RestaurantQuery(dish, place).placeName)
        val menu = MenuUi(name, dish, page = page?.takeIf { it.items.isNotEmpty() })
        if (f.match != null) {
            estimateInto(app, f.match, name, page?.host, menu)
            return
        }
        ui.value = LogUi(
            menu = menu.copy(
                note = when {
                    page == null || (page.items.isEmpty() && page.text.length < 200) -> f.note
                        ?: "Couldn't read a menu there. Some sites block apps; open the menu in your browser and share it to Daily Facts."
                    page.items.isEmpty() -> "Couldn't pick out the dishes on ${page.host}." + if (dish.isNotBlank()) " \"$dish\" isn't on it either." else ""
                    dish.isNotBlank() -> "Couldn't find \"$dish\" on the menu. Pick it below."
                    else -> null
                },
            ),
        )
    }

    /** A dish picked from the menu list. */
    fun pick(context: Context, item: MenuItem) {
        if (working) return
        val m = ui.value.menu ?: MenuUi()
        val app = context.applicationContext
        ui.update { it.copy(busy = "Estimating ${item.name}…", error = null) }
        job = AppScope.scope.launch { estimateInto(app, item, m.page?.title?.ifBlank { null } ?: m.place, m.page?.host, m) }
    }

    /** No menu: estimate from the dish's name alone ("brisket sandwich"). */
    fun estimateByName(context: Context, place: String, dish: String) {
        if (working || dish.isBlank()) return
        val app = context.applicationContext
        val m = ui.value.menu ?: MenuUi(place, dish)
        ui.update { it.copy(busy = "Estimating ${dish.trim()}…", error = null) }
        job = AppScope.scope.launch {
            estimateInto(app, MenuItem(MenuSearch.titleCase(dish)), MenuSearch.titleCase(RestaurantQuery(dish, place).placeName), null, m)
        }
    }

    private suspend fun estimateInto(app: Context, item: MenuItem, place: String, source: String?, menu: MenuUi) {
        ui.update { it.copy(busy = "Estimating ${item.name}…", error = null) }
        val e = runCatching { Dishes.estimate(app, item, place, source) { s -> busy(s) } }
        e.onFailure { ex ->
            Diag.log("Dish estimate \"${item.name.take(30)}\" failed: ${ex.message}")
            ui.value = LogUi(menu = menu, error = "The estimate failed (${ex.message}). Try again.")
        }
        e.onSuccess { est ->
            ui.value = LogUi(
                menu = menu,
                dish = est.takeIf { it.lookup.items.isNotEmpty() },
                error = if (est.lookup.items.isEmpty()) {
                    if (DishParts.kind(item.name, item.description, item.section) == DishParts.Kind.Plate || DishParts.hasChoice(item.description))
                        "${item.name} depends on what you picked. Type it in the food box instead, like \"1/2 lb brisket, mac and cheese, beans\"."
                    else "There's not enough about ${item.name} to estimate it. Type what was in it, like \"brisket sandwich with pickles\"."
                } else null,
            )
        }
    }

    /** A side or extra typed under the dish ("mac and cheese"), looked up and added to it. */
    fun addToDish(context: Context, text: String) {
        val e = ui.value.dish ?: return
        if (working || text.isBlank()) return
        val app = context.applicationContext
        ui.update { it.copy(busy = "Adding $text…", error = null) }
        job = AppScope.scope.launch {
            val r = runCatching { Lookup.run(app, text) { s -> busy(s) } }.getOrNull()
            ui.update { cur ->
                val d = cur.dish ?: e
                cur.copy(
                    busy = null,
                    dish = if (r != null && r.items.isNotEmpty()) d.copy(lookup = d.lookup.copy(items = d.lookup.items + r.items)) else d,
                    error = if (r == null || r.items.isEmpty()) "Nothing in the food database matched \"$text\"." else null,
                )
            }
        }
    }

    fun setDish(e: DishEstimate?) = ui.update { it.copy(dish = e) }

    /** From the estimate back to the menu's dishes. */
    fun backToMenu() = ui.update { it.copy(dish = null, error = null) }

    fun error(message: String) = ui.update { it.copy(error = message, busy = null) }
    fun setResult(r: LookupResult?) = ui.update { it.copy(result = r) }
    fun setScanned(p: Product?) = ui.update { it.copy(scanned = p, unknownCode = null, error = null) }
    fun clearUnknown() = ui.update { it.copy(unknownCode = null, error = null) }
    fun clear() {
        ui.value = LogUi()
    }
}
