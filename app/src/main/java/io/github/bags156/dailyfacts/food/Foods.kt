package io.github.bags156.dailyfacts.food

import android.content.Context
import io.github.bags156.dailyfacts.ai.AiEngine
import io.github.bags156.dailyfacts.ai.AiTasks
import io.github.bags156.dailyfacts.ai.AppScope
import io.github.bags156.dailyfacts.ai.Diag
import io.github.bags156.dailyfacts.ai.GemmaEngine
import io.github.bags156.dailyfacts.ai.LocalAi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The bundled USDA food table, loaded once (about half a second) the first time it's needed. */
object Foods {
    private var db: FoodDb? = null
    private val lock = Mutex()

    suspend fun get(context: Context): FoodDb = withContext(Dispatchers.Default) {
        lock.withLock {
            db ?: run {
                val t0 = System.currentTimeMillis()
                val loaded = runCatching { context.assets.open("foods.dat").use { FoodDb.load(it) } }
                    .onFailure { android.util.Log.e("DailyFacts", "food database failed to load", it) }
                    .getOrThrow()
                android.util.Log.i("DailyFacts", "food database: ${loaded.foods.size} foods in ${System.currentTimeMillis() - t0} ms")
                loaded.also { db = it }
            }
        }
    }
}

/** One food from a lookup: what was typed, the database matches, and which one is chosen. */
data class LookupItem(val parsed: ParsedItem, val candidates: List<DbFood>, val choice: Int = 0) {
    val food: DbFood get() = candidates[choice.coerceIn(0, candidates.lastIndex)]
    val resolved: Resolved get() = FoodParser.resolve(food, parsed)
    val amount: Double get() = parsed.amount ?: 1.0

    fun withAmount(a: Double): LookupItem {
        val g = parsed.unit?.let { FoodParser.gramsFor(a, it) }
        val scaledAi = if (g == null && parsed.grams != null) parsed.grams * a / amount else g
        return copy(parsed = parsed.copy(amount = a, grams = scaledAi))
    }
}

data class LookupResult(
    val items: List<LookupItem>,
    val usedAi: Boolean,
    val missing: List<String>,
    /** Why the AI wasn't used this time (timed out, failed), shown under the result. */
    val aiNote: String? = null,
)

object Lookup {
    /**
     * Text to foods: the on-device AI splits it into foods and amounts when it's ready (the plain parser
     * otherwise, or if the AI fails or takes too long), the database search finds candidates, and the AI
     * picks the closest match. [status] reports what's happening for the screen.
     */
    suspend fun run(context: android.content.Context, text: String, status: (String) -> Unit = {}): LookupResult {
        status("Searching the food database…")
        val db = Foods.get(context)
        // Coffee drinks the database doesn't list become their parts ("cortado": espresso and milk), without asking the AI.
        val (rest, recipe) = FoodParser.drinkRecipes(text)
        if (recipe.isNotEmpty()) {
            val drinks = match(context, recipe, false, status)
            if (rest.isBlank()) return drinks
            val other = read(context, db, rest, status)
            return other.copy(items = drinks.items + other.items, missing = drinks.missing + other.missing)
        }
        return read(context, db, text, status)
    }

    /**
     * Simple entries the database already matches word for word ("banana", "fried egg", "2 slices pizza") skip the
     * AI: it adds a wait (and, for Gemma, loading it) without improving the match.
     */
    private suspend fun plainIsEnough(db: FoodDb, text: String): List<ParsedItem>? {
        if (Regex("""\b(i|i'm|we|my|had|ate|got|for|then|also|some)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) return null
        val parsed = FoodParser.parse(text)
        if (parsed.isEmpty() || parsed.size > 4) return null
        val ok = withContext(Dispatchers.Default) {
            parsed.all { p ->
                val words = FoodDb.tokens(p.query)
                val top = db.search(p.query, 1, p.unit).firstOrNull()
                words.isNotEmpty() && top != null && FoodDb.coverage(top.description, p.query) >= words.size
            }
        }
        return if (ok) parsed else null
    }

    private suspend fun read(context: android.content.Context, db: FoodDb, text: String, status: (String) -> Unit): LookupResult {
        plainIsEnough(db, text)?.let { return match(context, it, false, status) }
        val label = LocalAi.engine.value.label
        var aiNote: String? = null
        var aiItems: List<ParsedItem>? = null
        if (LocalAi.ready && LocalAi.useForLookups) {
            val cold = LocalAi.engine.value == AiEngine.Gemma && !GemmaEngine.loaded
            status(if (cold) "Loading $label into memory. This takes a few seconds the first time…" else "Reading with $label…")
            val t0 = System.currentTimeMillis()
            val r = AppScope.within(if (cold) 120_000 else 45_000) { AiTasks.parseMeal(context, text) }
            val ms = System.currentTimeMillis() - t0
            when {
                r == null -> {
                    aiNote = "$label didn't answer within ${Diag.seconds(if (cold) 120_000 else 45_000)}, so this used the plain database search."
                    Diag.log("Lookup \"${text.take(40)}\": $label timed out after ${Diag.seconds(ms)}")
                }
                r.isFailure -> {
                    aiNote = "$label couldn't read that (${r.exceptionOrNull()?.message ?: "error"}), so this used the plain database search."
                    Diag.log("Lookup \"${text.take(40)}\": $label failed after ${Diag.seconds(ms)}: ${r.exceptionOrNull()?.message}")
                }
                r.getOrNull().isNullOrEmpty() -> {
                    aiNote = "$label's answer wasn't usable, so this used the plain database search."
                    Diag.log("Lookup \"${text.take(40)}\": $label gave no foods (${Diag.seconds(ms)})")
                }
                else -> {
                    aiItems = r.getOrNull()
                    Diag.log("Lookup \"${text.take(40)}\": $label found ${aiItems!!.size} in ${Diag.seconds(ms)}")
                }
            }
        }
        val parsed = aiItems?.map { FoodParser.keepCooking(it, text) } ?: FoodParser.parse(text)
        return match(context, parsed, aiItems != null, status).copy(aiNote = aiNote)
    }

    /** Foods with amounts to database entries; the on-device AI picks among close matches when [aiPick]. */
    suspend fun match(context: Context, parsed: List<ParsedItem>, aiPick: Boolean, status: (String) -> Unit = {}): LookupResult {
        status("Matching foods…")
        val db = Foods.get(context)
        val found = withContext(Dispatchers.Default) { parsed.map { p -> p to db.search(p.query, 6, p.unit) } }
        var items = found.filter { it.second.isNotEmpty() }.map { LookupItem(it.first, it.second) }
        if (aiPick && LocalAi.ready && items.any { it.candidates.size > 1 }) {
            status("Picking the closest matches with ${LocalAi.engine.value.label}…")
            val picks = AppScope.within(30_000) { AiTasks.pickMatches(context, items) }?.getOrNull()
            // The AI only overrides the search's best match when its pick has more of the words you typed
            // ("fried egg": a fried egg over "egg, cooked"); otherwise the search's ranking stands.
            if (picks != null) items = items.mapIndexed { i, it ->
                val p = (picks.getOrNull(i) ?: 0).coerceIn(0, it.candidates.lastIndex)
                val better = p != 0 && FoodDb.coverage(it.candidates[p].description, it.parsed.text) > FoodDb.coverage(it.candidates[0].description, it.parsed.text)
                if (better) it.copy(choice = p) else it
            }
        }
        return LookupResult(items, aiPick, found.filter { it.second.isEmpty() }.map { it.first.text })
    }
}
