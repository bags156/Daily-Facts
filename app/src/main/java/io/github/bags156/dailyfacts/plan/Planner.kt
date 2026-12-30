package io.github.bags156.dailyfacts.plan

import io.github.bags156.dailyfacts.data.Target
import io.github.bags156.dailyfacts.data.Food
import io.github.bags156.dailyfacts.data.TargetKind
import io.github.bags156.dailyfacts.data.newId
import java.time.LocalDate
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/** One line of the shopping list. */
data class ShopLine(
    val item: ShopItem,
    /** Grams the week's recipes use. */
    val grams: Double,
    /** Packages to buy (for pantry items, what a whole one costs if you're out). */
    val packages: Int,
    val price: Double,
    /** Recipes that use it. */
    val usedIn: List<String>,
    /** Grams left over from last week's staples that this week uses first. */
    val onHand: Double = 0.0,
) {
    val cost: Double get() = packages * price

    /** Grams of it still in the kitchen after this week. */
    val left: Double get() = (onHand + packages * item.packG - grams).coerceAtLeast(0.0)
}

data class ShoppingList(val lines: List<ShopLine>) {
    val toBuy: List<ShopLine> get() = lines.filter { !it.item.pantry }
    val pantry: List<ShopLine> get() = lines.filter { it.item.pantry }

    /** What the cart comes to at checkout (everything but pantry items). */
    val checkout: Double get() = toBuy.sumOf { it.cost }

    /** What's left of the staples bought this week (rice, oats, frozen, cans) is still worth this much next week. */
    val carriesOver: Double get() = toBuy.filter { it.item.keeps }.sumOf { it.price * it.left / it.item.packG }

    /** Perishables bought but not used: the waste. */
    val wasted: Double get() = toBuy.filter { !it.item.keeps }.sumOf { it.price * it.left / it.item.packG }

    /** Staples still in the kitchen afterwards, for next week's plan to use first. */
    val leftovers: Map<String, Double> get() = toBuy.filter { it.item.keeps && it.left > 1 }.associate { it.item.key to it.left }
}

/** How well a week's plan covers one nutrient, for your share of the meals. */
data class Coverage(val key: String, val amount: Double, val target: Double, val kind: TargetKind) {
    val ratio: Double get() = if (target <= 0) 1.0 else amount / target
}

/**
 * Picks a week of meals for a household on a grocery budget, aiming your portions at your calorie budget and
 * the week's meals at your nutrient targets.
 *
 * The search is a hill climb with restarts over which recipes fill which meals. A plan scores higher the more of
 * each nutrient target its meals cover (each planned meal is meant to bring that meal's share of the day:
 * breakfast 25%, lunch 30%, dinner 35%, leaving 10% for snacks), and lower for going over budget, sodium or
 * saturated fat, repeating a protein or a cuisine, or too many long cooks. It also likes a fish meal or two and a
 * meatless dinner. Lunches can be the leftovers of the night before when that dinner keeps.
 */
class Planner(
    private val data: PlannerData,
    private val nutrition: Nutrition,
    /** Your daily targets, from your plan. */
    private val targets: Map<String, Target>,
    /** Your daily calorie budget. */
    private val kcalBudget: Int,
    private val prices: Map<String, Double> = emptyMap(),
) {
    private fun price(item: ShopItem) = prices[item.key] ?: item.price

    fun recipe(id: String): Recipe? = data.recipe(id)

    fun item(key: String): ShopItem? = data.items[key]

    /** When the estimated prices were written, as yyyy-MM. */
    val pricesAsOf: String get() = data.pricesAsOf

    /** Your portion of [recipeId] when eaten as [meal]: scaled toward that meal's share of your calories. */
    fun portion(recipeId: String, meal: Meal): Double {
        val k = nutrition.kcal(recipeId)
        if (k <= 0) return 1.0
        val p = kcalBudget * meal.share / k
        return (Math.round(min(1.5, max(0.75, p)) * 20) / 20.0)
    }

    fun allowed(settings: PlanSettings): List<Recipe> {
        val avoid = settings.avoid.map { it.trim().lowercase() }.filter { it.length >= 3 }
        if (avoid.isEmpty()) return data.recipes
        return data.recipes.filter { r ->
            val words = buildList {
                add(r.name.lowercase()); add(r.protein.lowercase())
                if (r.fish) add("fish seafood")
                if (!r.veg) add("meat")
                r.ingredients.forEach { i -> data.items[i.item]?.let { add(it.name.lowercase()); it.food?.let { f -> add(f.lowercase()) } } }
            }.joinToString(" ")
            avoid.none { a -> Regex("\\b${Regex.escape(a.removeSuffix("s"))}").containsMatchIn(words) }
        }
    }

    /* ---------- the shape of a week ---------- */

    private class Shape(val dinners: Int, val lunches: Int, val breakfastDays: Int, val breakfastKinds: Int)

    /** A candidate: recipe ids for each dinner, each lunch (null = last night's leftovers), and the breakfasts to rotate. */
    private data class Pick(val dinners: List<String>, val lunches: List<String?>, val breakfasts: List<String>)

    private fun slotsOf(p: Pick, shape: Shape, locked: Map<String, Slot>): List<Slot> {
        val out = ArrayList<Slot>()
        for (d in 0 until shape.breakfastDays) {
            val id = p.breakfasts[d % p.breakfasts.size]
            out += Slot(Meal.Breakfast, d, id, portion(id, Meal.Breakfast), locked = locked.values.any { it.meal == Meal.Breakfast && it.recipeId == id })
        }
        for (d in 0 until shape.lunches) {
            val id = p.lunches[d]
            out += if (id == null) {
                val dinner = p.dinners[d - 1]
                Slot(Meal.Lunch, d, dinner, portion(dinner, Meal.Lunch), leftoverOf = d - 1, locked = locked["Lunch-$d"]?.locked == true)
            } else {
                Slot(Meal.Lunch, d, id, portion(id, Meal.Lunch), locked = locked["Lunch-$d"]?.locked == true)
            }
        }
        for (d in 0 until shape.dinners) {
            val id = p.dinners[d]
            out += Slot(Meal.Dinner, d, id, portion(id, Meal.Dinner), locked = locked["Dinner-$d"]?.locked == true)
        }
        return out
    }

    /* ---------- money ---------- */

    fun shoppingList(slots: List<Slot>, people: Int, onHand: Map<String, Double> = emptyMap()): ShoppingList {
        val grams = LinkedHashMap<String, Double>()
        val used = LinkedHashMap<String, LinkedHashSet<String>>()
        for (s in slots) {
            val r = data.recipe(s.recipeId) ?: continue
            val servings = s.portion + (people - 1).coerceAtLeast(0)
            for (ing in r.ingredients) {
                grams[ing.item] = (grams[ing.item] ?: 0.0) + ing.g * servings
                used.getOrPut(ing.item) { LinkedHashSet() } += r.name
            }
        }
        val lines = grams.mapNotNull { (key, g) ->
            val item = data.items[key] ?: return@mapNotNull null
            val have = if (item.pantry) 0.0 else min(g, onHand[key] ?: 0.0)
            val need = g - have
            val packs = when {
                item.pantry -> 1
                need <= item.packG * 0.03 -> 0
                else -> max(1, ceil(need / item.packG - if (item.each) 0.15 else 0.08).toInt())
            }
            ShopLine(item, g, packs, price(item), used[key].orEmpty().toList(), onHand = onHand[key] ?: 0.0)
        }
        return ShoppingList(lines.sortedWith(compareBy({ SECTIONS.indexOf(it.item.section).let { i -> if (i < 0) 99 else i } }, { it.item.name })))
    }


    /* ---------- nutrition ---------- */

    /** Your intake from [slots] against what those meals should bring, per nutrient. */
    fun coverage(slots: List<Slot>): List<Coverage> {
        val sum = HashMap<String, Double>()
        var share = 0.0
        for (s in slots) {
            share += s.meal.share
            nutrition.of(s.recipeId).forEach { (k, v) -> sum[k] = (sum[k] ?: 0.0) + v * s.portion }
        }
        return targets.map { (k, t) -> Coverage(k, sum[k] ?: 0.0, t.amount * share, t.kind) }
    }

    /* ---------- the score ---------- */

    private fun score(slots: List<Slot>, settings: PlanSettings, onHand: Map<String, Double>): Double {
        var s = 0.0
        for (c in coverage(slots)) {
            val w = WEIGHTS[c.key] ?: continue
            when (c.kind) {
                TargetKind.AtLeast -> {
                    val r = min(1.0, c.ratio)
                    s += w * r
                    if (r < 0.6) s -= w * (0.6 - r) * 2
                }
                TargetKind.AtMost -> if (c.ratio > 1.0) s -= w * (c.ratio - 1.0) * 4
                else -> {}
            }
        }
        // The budget is the checkout. Under it, cheaper is a little better, and so is buying staples that will
        // still be there next week rather than produce that goes bad.
        val list = shoppingList(slots, settings.people, onHand)
        val cost = list.checkout
        if (cost > settings.budget) s -= (cost - settings.budget) / settings.budget * 60 + 1.0
        else s += (settings.budget - cost - 0.5 * list.carriesOver) / settings.budget * 1.5
        s -= list.wasted / settings.budget * 6

        val cooked = slots.filter { it.leftoverOf == null && it.meal != Meal.Breakfast }.map { data.recipe(it.recipeId)!! }
        val mains = slots.filter { it.meal != Meal.Breakfast }.distinctBy { it.recipeId }.map { data.recipe(it.recipeId)!! }
        mains.groupingBy { it.protein }.eachCount().values.forEach { n -> if (n > 2) s -= (n - 2) * 1.5 }
        mains.groupingBy { it.cuisine.substringBefore("-") }.eachCount().values.forEach { n -> if (n > 2) s -= (n - 2) * 1.0 }
        val fish = slots.count { it.meal != Meal.Breakfast && data.recipe(it.recipeId)!!.fish }
        s += min(fish, 2) * 0.6
        if (settings.dinners >= 3 && slots.any { it.meal == Meal.Dinner && data.recipe(it.recipeId)!!.veg }) s += 0.8
        val long = cooked.count { it.minutes > 40 }
        if (long > 2) s -= (long - 2) * 0.7
        val leftovers = slots.count { it.leftoverOf != null }
        if (leftovers > 3) s -= (leftovers - 3) * 0.8
        return s
    }

    /* ---------- the search ---------- */

    /**
     * Plans a week. Meals in [keep] marked locked stay as they are. Same [seed], same plan; a new seed gives
     * a different plan of about the same quality.
     */
    fun plan(
        settings: PlanSettings,
        weekStart: LocalDate,
        seed: Long,
        keep: List<Slot> = emptyList(),
        onHand: Map<String, Double> = emptyMap(),
    ): WeekPlan {
        val ok = allowed(settings)
        val dinners = ok.filter { it.meal == Meal.Dinner }.map { it.id }
        val lunchPool = ok.filter { it.meal == Meal.Lunch }.map { it.id }
        val breakfasts = ok.filter { it.meal == Meal.Breakfast }.map { it.id }
        // Foods to avoid can rule out every recipe for a meal; plan the rest.
        val shape = Shape(
            if (dinners.isEmpty()) 0 else min(settings.dinners, dinners.size),
            if (lunchPool.isEmpty()) 0 else min(settings.lunches, lunchPool.size + settings.dinners),
            if (breakfasts.isEmpty()) 0 else settings.breakfastDays,
            settings.breakfastKinds,
        )
        val locked = keep.filter { it.locked }.associateBy { it.key }
        val rnd = Random(seed)

        fun lockedDinner(d: Int) = locked["Dinner-$d"]?.recipeId
        fun lockedLunch(d: Int): Pair<Boolean, String?>? = locked["Lunch-$d"]?.let { true to if (it.leftoverOf != null) null else it.recipeId }
        val kinds = min(shape.breakfastKinds, max(1, breakfasts.size))
        // A breakfast rotates through the week, so locking it on any day locks its place in the rotation.
        fun lockedBreakfast(i: Int) = locked.values.firstOrNull { it.meal == Meal.Breakfast && it.day % kinds == i }?.recipeId

        fun leftoverOk(p: List<String>, d: Int) = d >= 1 && d - 1 < p.size && data.recipe(p[d - 1])?.batch == true

        fun random(): Pick {
            val ds = ArrayList<String>()
            val dPool = dinners.shuffled(rnd).toMutableList()
            for (d in 0 until shape.dinners) {
                val id = lockedDinner(d) ?: dPool.firstOrNull { it !in ds && locked.values.none { l -> l.meal == Meal.Dinner && l.recipeId == it } }
                    ?: dinners.random(rnd)
                ds += id
            }
            val ls = ArrayList<String?>()
            val lPool = lunchPool.shuffled(rnd)
            for (d in 0 until shape.lunches) {
                val l = lockedLunch(d)
                ls += when {
                    l != null -> if (l.second == null && leftoverOk(ds, d)) null else l.second ?: lPool.firstOrNull { it !in ls }
                    leftoverOk(ds, d) && rnd.nextDouble() < 0.4 -> null
                    else -> lPool.firstOrNull { it !in ls } ?: lunchPool.random(rnd)
                }
            }
            val bs = ArrayList<String>()
            val bPool = breakfasts.shuffled(rnd)
            for (i in 0 until kinds) {
                bs += lockedBreakfast(i) ?: bPool.firstOrNull { it !in bs } ?: breakfasts.random(rnd)
            }
            return Pick(ds, ls, bs)
        }

        fun neighbor(p: Pick): Pick {
            repeat(10) {
                when (rnd.nextInt(if (shape.breakfastDays > 0) 5 else 4)) {
                    0, 1 -> if (shape.dinners > 0) {
                        val d = rnd.nextInt(shape.dinners)
                        if (lockedDinner(d) == null) {
                            val id = dinners.random(rnd)
                            if (id !in p.dinners) {
                                val nd = p.dinners.toMutableList().also { it[d] = id }
                                // A leftover lunch the next day only works if the new dinner keeps.
                                val nl = p.lunches.toMutableList()
                                if (d + 1 < nl.size && nl[d + 1] == null && data.recipe(id)?.batch != true) nl[d + 1] = lunchPool.firstOrNull { it !in nl }
                                return Pick(nd, nl, p.breakfasts)
                            }
                        }
                    }
                    2, 3 -> if (shape.lunches > 0) {
                        val d = rnd.nextInt(shape.lunches)
                        if (lockedLunch(d) == null) {
                            val nl = p.lunches.toMutableList()
                            nl[d] = if (leftoverOk(p.dinners, d) && nl[d] != null && rnd.nextDouble() < 0.35) null
                            else lunchPool.random(rnd).takeIf { it !in nl } ?: return@repeat
                            return Pick(p.dinners, nl, p.breakfasts)
                        }
                    }
                    else -> if (p.breakfasts.isNotEmpty()) {
                        val i = rnd.nextInt(p.breakfasts.size)
                        if (lockedBreakfast(i) == null) {
                            val id = breakfasts.random(rnd)
                            if (id !in p.breakfasts) return Pick(p.dinners, p.lunches, p.breakfasts.toMutableList().also { it[i] = id })
                        }
                    }
                }
            }
            return p
        }

        var best: Pick? = null
        var bestScore = Double.NEGATIVE_INFINITY
        repeat(RESTARTS) {
            var cur = random()
            var curScore = score(slotsOf(cur, shape, locked), settings, onHand)
            var temp = 1.0
            repeat(STEPS) {
                val n = neighbor(cur)
                if (n !== cur) {
                    val ns = score(slotsOf(n, shape, locked), settings, onHand)
                    if (ns >= curScore || rnd.nextDouble() < Math.exp((ns - curScore) / temp)) {
                        cur = n
                        curScore = ns
                    }
                    if (curScore > bestScore) {
                        best = cur
                        bestScore = curScore
                    }
                }
                temp = max(0.02, temp * 0.993)
            }
            if (curScore > bestScore) {
                best = cur
                bestScore = curScore
            }
        }
        return WeekPlan(weekStart, slotsOf(best!!, shape, locked), settings, seed, onHand = onHand)
    }

    /**
     * Another recipe for one meal, everything else unchanged: the best few alternatives by score, one picked by
     * [seed] so tapping Swap again gives something else.
     */
    fun swap(plan: WeekPlan, key: String, seed: Long): WeekPlan {
        val slot = plan.slots.firstOrNull { it.key == key } ?: return plan
        val ok = allowed(plan.settings).filter { it.meal == slot.meal }
        val takenIds = plan.slots.filter { it.meal == slot.meal && it.key != key }.map { it.recipeId }.toSet()
        val options = ok.map { it.id }.filter { it != slot.recipeId && (slot.meal == Meal.Breakfast || it !in takenIds) }
        fun apply(id: String): List<Slot> = plan.slots.map { s ->
            when {
                s.key == key -> s.copy(recipeId = id, portion = portion(id, s.meal), leftoverOf = null, locked = false)
                // The same breakfast rotates through the week: change every day it falls on.
                slot.meal == Meal.Breakfast && s.meal == Meal.Breakfast && s.recipeId == slot.recipeId -> s.copy(recipeId = id, portion = portion(id, s.meal))
                // Tomorrow's leftovers follow tonight's dinner, unless the new dinner doesn't keep.
                slot.meal == Meal.Dinner && s.leftoverOf == slot.day -> if (data.recipe(id)?.batch == true) s.copy(recipeId = id, portion = portion(id, Meal.Lunch)) else s
                else -> s
            }
        }.let { slots ->
            // A leftover lunch whose dinner no longer keeps becomes the best lunch recipe not already planned.
            slots.map { s ->
                if (s.leftoverOf != null && slots.firstOrNull { it.meal == Meal.Dinner && it.day == s.leftoverOf }?.recipeId != s.recipeId) {
                    val lunch = allowed(plan.settings).filter { it.meal == Meal.Lunch && slots.none { o -> o.recipeId == it.id } }
                        .maxByOrNull { score(slots.map { o -> if (o.key == s.key) o.copy(recipeId = it.id, leftoverOf = null) else o }, plan.settings, plan.onHand) }
                    if (lunch != null) s.copy(recipeId = lunch.id, portion = portion(lunch.id, Meal.Lunch), leftoverOf = null) else s
                } else s
            }
        }
        val ranked = options.map { it to score(apply(it), plan.settings, plan.onHand) }.sortedByDescending { it.second }.take(4)
        if (ranked.isEmpty()) return plan
        val pick = ranked[Random(seed).nextInt(ranked.size)].first
        return plan.copy(slots = apply(pick))
    }

    /** Your portion of a planned meal as a log entry. */
    fun food(slot: Slot): Food {
        val r = data.recipe(slot.recipeId)!!
        val nu = nutrition.of(r.id).mapValues { it.value * slot.portion }
        val grams = r.ingredients.sumOf { it.g } * slot.portion
        return Food(
            id = newId(),
            name = r.name + if (slot.leftoverOf != null) " (leftovers)" else "",
            kcal = Math.round(nu["kcal"] ?: 0.0).toInt(),
            protein = Math.round(nu["pro"] ?: 0.0).toInt(),
            meal = slot.meal.label,
            grams = grams,
            portion = servings(slot.portion),
            nutrients = nu,
        )
    }

    companion object {
        fun servings(p: Double): String {
            val q = Math.round(p * 4) / 4.0
            return if (q == 1.0) "1 serving" else "${ShopItem.frac(q)} servings"
        }

        val SECTIONS = listOf("Produce", "Meat & seafood", "Dairy & eggs", "Frozen", "Grains & bread", "Canned & dry", "Pantry")

        /** How much each nutrient counts in a plan's score. Protein and fiber are what keep you full on a deficit. */
        val WEIGHTS = mapOf(
            "pro" to 3.0, "fib" to 2.5, "k" to 1.5, "ca" to 1.5, "mg" to 1.2, "fe" to 1.0, "zn" to 1.0, "vA" to 1.0, "vC" to 1.0,
            "vD" to 1.2, "vE" to 0.8, "vK" to 0.6, "b6" to 0.6, "b12" to 0.8, "fol" to 1.0, "na" to 2.0, "sat" to 1.5,
        )
        const val RESTARTS = 6
        const val STEPS = 900
    }
}
