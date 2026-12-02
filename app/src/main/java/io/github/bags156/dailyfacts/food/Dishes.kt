package io.github.bags156.dailyfacts.food

import android.content.Context
import android.content.SharedPreferences
import io.github.bags156.dailyfacts.ai.AiEngine
import io.github.bags156.dailyfacts.ai.AiTasks
import io.github.bags156.dailyfacts.ai.AppScope
import io.github.bags156.dailyfacts.ai.Diag
import io.github.bags156.dailyfacts.ai.GemmaEngine
import io.github.bags156.dailyfacts.ai.LocalAi
import io.github.bags156.dailyfacts.data.Food
import io.github.bags156.dailyfacts.data.newId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

/** A restaurant dish broken into parts, each matched to the USDA database. Always an estimate. */
data class DishEstimate(
    val dish: MenuItem,
    /** The restaurant, as you wrote it or as its page names it. */
    val place: String,
    /** Where the description came from ("order.toasttab.com"), or null when there was none. */
    val source: String?,
    val lookup: LookupResult,
    /** Read by on-device AI (true) or by the app's own portion rules. */
    val byAi: Boolean,
    /** The menu offers a side or other choice that isn't included. */
    val choice: Boolean,
    /** Calories the restaurant itself lists for the dish, when it does. */
    val listedKcal: Int? = null,
) {
    val kcal: Int get() = lookup.items.sumOf { it.food.toFood(it.resolved.grams, it.resolved.label, "").kcal }

    /** Every part scaled so the total matches what the restaurant lists (portions are the unknown; the mix stays). */
    fun matchListed(): DishEstimate {
        val target = listedKcal ?: return this
        val now = kcal.takeIf { it > 0 } ?: return this
        val f = target.toDouble() / now
        return copy(lookup = lookup.copy(items = lookup.items.map { it.withAmount((it.amount * f * 100).roundToInt() / 100.0) }))
    }
}

object Dishes {
    /**
     * Parts with portions (on-device AI when it's ready, the app's rules otherwise or when the AI's answer
     * doesn't hold up), then database matches.
     */
    suspend fun estimate(context: Context, dish: MenuItem, place: String, source: String?, status: (String) -> Unit): DishEstimate {
        val rules = DishParts.guess(dish.name, dish.description, dish.section)
        var parts: List<ParsedItem>? = null
        var note: String? = null
        if (LocalAi.ready && LocalAi.useForLookups) {
            val label = LocalAi.engine.value.label
            val cold = LocalAi.engine.value == AiEngine.Gemma && !GemmaEngine.loaded
            status(if (cold) "Loading $label into memory. This takes a few seconds the first time…" else "Working out what's in the ${dish.name} with $label…")
            val r = AppScope.within(if (cold) 120_000 else 45_000) { AiTasks.dishParts(context, dish.name, dish.description, place) }
            val ai = r?.getOrNull().orEmpty()
            when {
                r == null -> note = "$label didn't answer in time, so this uses the app's typical restaurant portions."
                r.isFailure -> note = "$label couldn't read the dish, so this uses the app's typical restaurant portions."
                ai.isEmpty() -> note = "$label's answer wasn't usable, so this uses the app's typical restaurant portions."
                // An answer that misses most of what the menu lists isn't better than the rules.
                ai.size < rules.size - 2 -> note = "$label's answer left out parts of the dish, so this uses the app's typical restaurant portions."
                else -> parts = ai
            }
            Diag.log("Dish \"${dish.name.take(30)}\": ${if (parts != null) "$label gave ${ai.size} parts" else note}")
        }
        val used = parts ?: rules
        val result = if (used.isEmpty()) LookupResult(emptyList(), false, emptyList())
        else Lookup.match(context, used, parts != null, status)
        return DishEstimate(dish, place, source, result.copy(aiNote = note), parts != null, DishParts.hasChoice(dish.description), dish.kcal)
    }

    /**
     * Chain restaurants are often in the USDA database by name ("Big Mac (McDonalds)", "CRACKER BARREL,
     * coleslaw"). Returns that entry when the database clearly has this dish from this restaurant.
     */
    suspend fun chainMatch(context: Context, q: RestaurantQuery): LookupResult? {
        val db = Foods.get(context)
        val placeWords = q.placeName.lowercase(Locale.US).split(Regex("""[^a-z0-9']+""")).map { it.replace("'", "").removeSuffix("s") }.filter { it.length >= 4 }
        if (placeWords.isEmpty()) return null
        val hits = withContext(Dispatchers.Default) { db.search("${q.dish} ${q.placeName}", 6) }
        val dishWords = FoodDb.tokens(q.dish).toSet()
        val hit = hits.firstOrNull { f ->
            val d = MenuMatch.compact(f.description)
            placeWords.any { it in d } && dishWords.isNotEmpty() && dishWords.all { w -> w in FoodDb.tokens(f.description) || MenuMatch.compact(w) in d }
        } ?: return null
        val parsed = ParsedItem(q.dish, q.dish)
        return LookupResult(listOf(LookupItem(parsed, listOf(hit) + hits.filter { it != hit }.take(4))), false, emptyList())
    }

    /** The whole dish as one logged food: "Woo Pig · Wright's BBQ", summed nutrients, marked as an estimate. */
    fun toFood(e: DishEstimate, meal: String): Food {
        val parts = e.lookup.items.map { it.food.toFood(it.resolved.grams, it.resolved.label, meal) }
        val nu = HashMap<String, Double>()
        parts.forEach { p -> p.nutrients.forEach { (k, v) -> nu[k] = (nu[k] ?: 0.0) + v } }
        val place = e.place.takeIf { it.isNotBlank() && !e.dish.name.contains(it, ignoreCase = true) }
        return Food(
            id = newId(),
            name = (e.dish.name + (place?.let { " · $it" } ?: "")).take(120),
            kcal = (nu["kcal"] ?: parts.sumOf { it.kcal }.toDouble()).roundToInt(),
            protein = (nu["pro"] ?: 0.0).roundToInt(),
            meal = meal,
            est = true,
            grams = parts.sumOf { it.grams ?: 0.0 }.takeIf { it > 0 },
            portion = "restaurant estimate",
            nutrients = nu,
        )
    }
}

/** The web search key for finding menus from inside the app. Stored only on this phone. */
object SearchKey {
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    }

    val key: String? get() = prefs?.getString("searchKey", null)?.trim()?.takeIf { it.length >= 8 }

    val provider: SearchProvider? get() = key?.let { SearchProvider.forKey(it) }

    fun set(value: String?) {
        prefs?.edit()?.apply { if (value.isNullOrBlank()) remove("searchKey") else putString("searchKey", value.trim()) }?.apply()
    }
}
