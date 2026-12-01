package io.github.bags156.dailyfacts.food

import android.content.Context
import io.github.bags156.dailyfacts.ai.AiTasks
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
                val loaded = runCatching { context.assets.open("foods.tsv.gz").use { FoodDb.load(it) } }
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

data class LookupResult(val items: List<LookupItem>, val usedAi: Boolean, val missing: List<String>)

object Lookup {
    /**
     * Text to foods: the on-device AI splits it into foods and amounts when it's ready (the plain parser
     * otherwise), the database search finds candidates, and the AI picks the closest match.
     */
    suspend fun run(context: android.content.Context, text: String): LookupResult {
        val db = Foods.get(context)
        val aiItems = if (LocalAi.ready) runCatching { AiTasks.parseMeal(context, text) }.getOrNull()?.takeIf { it.isNotEmpty() } else null
        val parsed = aiItems ?: FoodParser.parse(text)
        val found = parsed.map { p -> p to db.search(p.query, 6, p.unit) }
        var items = found.filter { it.second.isNotEmpty() }.map { LookupItem(it.first, it.second) }
        if (aiItems != null && items.any { it.candidates.size > 1 }) {
            val picks = runCatching { AiTasks.pickMatches(context, items) }.getOrNull()
            if (picks != null) items = items.mapIndexed { i, it -> it.copy(choice = (picks.getOrNull(i) ?: 0).coerceIn(0, it.candidates.lastIndex)) }
        }
        return LookupResult(items, aiItems != null, found.filter { it.second.isEmpty() }.map { it.first.text })
    }
}
