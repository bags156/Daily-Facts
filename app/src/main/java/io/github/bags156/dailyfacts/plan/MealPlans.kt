package io.github.bags156.dailyfacts.plan

import android.content.Context
import androidx.core.util.AtomicFile
import io.github.bags156.dailyfacts.data.AppData
import io.github.bags156.dailyfacts.data.Repository
import io.github.bags156.dailyfacts.data.plan
import io.github.bags156.dailyfacts.data.targets
import io.github.bags156.dailyfacts.data.trend
import io.github.bags156.dailyfacts.food.Foods
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/**
 * The week's meal plan, your planner settings and the prices you've corrected, kept in one file in the app's
 * private storage (separate from the food log).
 */
object MealPlans {
    data class State(
        val plan: WeekPlan? = null,
        val settings: PlanSettings = PlanSettings(),
        /** Prices you've corrected, by item. */
        val prices: Map<String, Double> = emptyMap(),
        val busy: Boolean = false,
        val error: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var file: File? = null
    private var data: PlannerData? = null
    private var nutrition: Nutrition? = null
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex()

    /** Debug builds only: nothing is saved. */
    var demo = false

    /** Debug builds only (screenshots): "list" scrolls to the shopping list, a slot key opens that recipe. */
    var debugView: String? = null

    fun init(context: Context) {
        val f = File(context.filesDir, "meal-plan.json").also { file = it }
        if (!f.exists()) return
        runCatching {
            val o = JSONObject(AtomicFile(f).readFully().toString(Charsets.UTF_8))
            _state.value = State(
                plan = o.optJSONObject("plan")?.let { WeekPlan.fromJson(it) },
                settings = PlanSettings.fromJson(o.optJSONObject("settings")),
                prices = o.optJSONObject("prices")?.let { p -> p.keys().asSequence().associateWith { p.getDouble(it) } }.orEmpty(),
            )
        }.onFailure { android.util.Log.e("DailyFacts", "meal plan failed to load", it) }
    }

    private fun save() {
        val f = file ?: return
        if (demo) return
        val s = _state.value
        val o = JSONObject()
            .put("v", 1)
            .put("settings", s.settings.toJson())
            .put("prices", JSONObject().apply { s.prices.forEach { (k, v) -> put(k, v) } })
            .apply { s.plan?.let { put("plan", it.toJson()) } }
        io.launch {
            lock.withLock {
                val af = AtomicFile(f)
                val out = af.startWrite()
                try {
                    out.write(o.toString().toByteArray(Charsets.UTF_8))
                    af.finishWrite(out)
                } catch (e: Exception) {
                    af.failWrite(out)
                }
            }
        }
    }

    private fun set(f: (State) -> State) {
        _state.update(f)
        save()
    }

    suspend fun data(context: Context): PlannerData = withContext(Dispatchers.Default) {
        data ?: PlannerData.parse(context.assets.open("planner.json").bufferedReader().use { it.readText() }).also { data = it }
    }

    /** A planner for you as you are now: your calorie budget and nutrient targets from your plan. */
    suspend fun planner(context: Context, app: AppData, prices: Map<String, Double> = _state.value.prices): Planner? {
        val p = app.profile ?: return null
        val pl = plan(p, trend(app.weights).lastOrNull()?.avg ?: p.wt)
        val d = data(context)
        val n = nutrition ?: withContext(Dispatchers.Default) { Nutrition(d, Foods.get(context)) }.also { nutrition = it }
        return Planner(d, n, targets(p, pl), pl.budget, prices)
    }

    private fun run(context: Context, app: AppData, work: suspend (Planner) -> WeekPlan?) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        io.launch {
            val r = runCatching {
                val p = planner(context, app) ?: error("Set up your plan first; portions are sized to your calorie budget.")
                withContext(Dispatchers.Default) { work(p) }
            }
            r.onSuccess { plan -> set { it.copy(plan = plan ?: it.plan, busy = false) } }
            r.onFailure { e ->
                android.util.Log.e("DailyFacts", "meal planning failed", e)
                _state.update { it.copy(busy = false, error = e.message ?: "Planning failed.") }
            }
        }
    }

    /** The week the plan is for: a new plan for the current week, or for next week once this one is ending. */
    fun weekFor(today: LocalDate, current: WeekPlan?): LocalDate {
        val next = WeekPlan.nextWeekStart(today)
        return if (current != null && current.weekStart >= next) current.weekStart else next
    }

    /** Is [plan]'s week over or nearly over (Friday on), so the next plan is for the week after? */
    fun ending(plan: WeekPlan, today: LocalDate): Boolean = WeekPlan.nextWeekStart(today) > plan.weekStart

    /**
     * Plans a week. With [settings], saves them first. Locked meals stay when re-planning the same week; a plan
     * for the following week starts with what's left of this week's staples.
     */
    fun make(context: Context, app: AppData, settings: PlanSettings? = null) {
        if (settings != null) set { it.copy(settings = settings) }
        val s = _state.value
        val today = LocalDate.now()
        val week = weekFor(today, s.plan)
        val cur = s.plan
        val sameWeek = cur != null && cur.weekStart == week
        run(context, app) { p ->
            val onHand = when {
                cur == null -> emptyMap()
                sameWeek -> cur.onHand
                // The new week uses what's left of the staples bought for the last one.
                else -> p.shoppingList(cur.slots, cur.settings.people, cur.onHand).leftovers
            }
            val keep = if (sameWeek) cur!!.slots else emptyList()
            p.plan(_state.value.settings, week, if (demo) 1L else System.nanoTime(), keep, onHand)
                .copy(bought = if (sameWeek) cur!!.bought else emptySet(), logged = if (sameWeek) cur!!.logged else emptySet())
        }
    }

    fun swap(context: Context, app: AppData, key: String) {
        val cur = _state.value.plan ?: return
        run(context, app) { p -> p.swap(cur, key, System.nanoTime()) }
    }

    /** Locks or unlocks a meal so re-planning keeps it. A breakfast locks on every day it rotates to. */
    fun toggleLock(key: String) = set { s ->
        s.copy(plan = s.plan?.let { pl ->
            val slot = pl.slots.firstOrNull { it.key == key } ?: return@let pl
            val on = !slot.locked
            pl.copy(slots = pl.slots.map {
                if (it.key == key || (slot.meal == Meal.Breakfast && it.meal == Meal.Breakfast && it.recipeId == slot.recipeId)) it.copy(locked = on) else it
            })
        })
    }

    fun toggleBought(item: String) = set { s ->
        s.copy(plan = s.plan?.let { it.copy(bought = if (item in it.bought) it.bought - item else it.bought + item) })
    }

    /** Your price for an item; null goes back to the estimate. */
    fun setPrice(item: String, price: Double?) = set { s ->
        s.copy(prices = if (price == null || price <= 0) s.prices - item else s.prices + (item to Math.round(price * 100) / 100.0))
    }

    fun forget() = set { it.copy(plan = null) }

    fun logKey(plan: WeekPlan, slot: Slot) = "${plan.date(slot.day)}/${slot.meal.name}"

    /** Adds your portion of a planned meal to the log for its day; returns a function that takes it back out. */
    fun log(planner: Planner, slot: Slot): (() -> Unit)? {
        val plan = _state.value.plan ?: return null
        val food = planner.food(slot)
        val date = plan.date(slot.day).toString()
        val key = logKey(plan, slot)
        Repository.addFood(date, listOf(food))
        set { s -> s.copy(plan = s.plan?.let { it.copy(logged = it.logged + key) }) }
        return {
            Repository.removeFood(date, food.id)
            set { s -> s.copy(plan = s.plan?.let { it.copy(logged = it.logged - key) }) }
        }
    }

    /** Screenshots: a plan for the sample profile, never saved. */
    fun enterDemo(context: Context, app: AppData) {
        demo = true
        if (_state.value.plan == null) make(context, app)
    }
}
