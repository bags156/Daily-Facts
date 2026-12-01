package io.github.bags156.dailyfacts.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.util.AtomicFile
import io.github.bags156.dailyfacts.health.SleepSource
import io.github.bags156.dailyfacts.health.StepsSource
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
import java.io.File
import java.time.LocalDate

data class Settings(
    val stepsSync: Boolean = false,
    val sleepSync: Boolean = false,
    val lastStepsSync: Long = 0,
)

/**
 * The whole log lives in one JSON file in the app's private storage, written atomically after
 * every change. Nothing in it leaves the phone.
 */
object Repository {
    private lateinit var file: File
    private lateinit var prefs: SharedPreferences
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeLock = Mutex()

    private val _data = MutableStateFlow(AppData())
    val data: StateFlow<AppData> = _data.asStateFlow()

    private val _settings = MutableStateFlow(Settings())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    /** Debug builds only: sample data for screenshots, never saved. */
    var demo = false
        private set

    fun init(context: Context) {
        file = File(context.filesDir, "daily-facts.json")
        prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        _data.value = runCatching { AppData.parse(AtomicFile(file).readFully().toString(Charsets.UTF_8)) }
            .getOrDefault(AppData())
        _settings.value = Settings(
            stepsSync = prefs.getBoolean(KEY_STEPS, false),
            sleepSync = prefs.getBoolean(KEY_SLEEP, false),
            lastStepsSync = prefs.getLong(KEY_LAST_STEPS, 0),
        )
        // 0.1.x kept an optional Claude API key; the AI is on the phone now, so forget it.
        if (prefs.contains("claudeKey")) {
            prefs.edit().remove("claudeKey").apply()
            runCatching { java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry("dailyfacts-claude") }
        }
    }

    fun enterDemo(data: AppData = Demo.build()) {
        demo = true
        _data.value = data
    }

    private fun update(f: (AppData) -> AppData) {
        val before = _data.value
        _data.update(f)
        if (_data.value != before) persist()
    }

    private fun persist() {
        if (demo) return
        io.launch {
            writeLock.withLock {
                val bytes = _data.value.toJson().toString().toByteArray(Charsets.UTF_8)
                val af = AtomicFile(file)
                val out = af.startWrite()
                try {
                    out.write(bytes)
                    af.finishWrite(out)
                } catch (e: Exception) {
                    af.failWrite(out)
                }
            }
        }
    }

    /* ---------- plan + weight ---------- */

    fun saveProfile(p: Profile, weighInToday: Boolean) {
        update { d ->
            val withP = d.copy(profile = p)
            if (weighInToday) withP.copy(weights = upsert(withP.weights, LocalDate.now().toString(), p.wt)) else withP
        }
    }

    fun logWeight(date: String, lb: Double) = update { it.copy(weights = upsert(it.weights, date, lb)) }

    /** Removes a weigh-in and returns a function that puts it back. */
    fun removeWeight(date: String): (() -> Unit)? {
        val w = _data.value.weights.firstOrNull { it.date == date } ?: return null
        update { d -> d.copy(weights = d.weights.filterNot { it.date == date }) }
        return { update { d -> d.copy(weights = upsert(d.weights, w.date, w.lb)) } }
    }

    private fun upsert(list: List<Weigh>, date: String, lb: Double): List<Weigh> =
        (list.filterNot { it.date == date } + Weigh(date, Math.round(lb * 10) / 10.0)).sortedBy { it.date }

    /* ---------- the day's log ---------- */

    fun addFood(date: String, items: List<Food>) = update { d -> d.withDay(date) { it.copy(food = it.food + items) } }

    fun removeFood(date: String, id: String): (() -> Unit)? {
        val list = _data.value.day(date).food
        val ix = list.indexOfFirst { it.id == id }
        if (ix < 0) return null
        val item = list[ix]
        update { d -> d.withDay(date) { day -> day.copy(food = day.food.filterNot { it.id == id }) } }
        return {
            update { d ->
                d.withDay(date) { day ->
                    day.copy(food = day.food.toMutableList().apply { add(ix.coerceAtMost(size), item) })
                }
            }
        }
    }

    fun setWater(date: String, oz: Int) = update { d -> d.withDay(date) { it.copy(water = oz.coerceIn(0, 1000)) } }

    fun setSteps(date: String, steps: Int) =
        update { d -> d.withDay(date) { it.copy(steps = steps.coerceIn(0, 200000), stepsManual = true) } }

    fun useHealthConnectSteps(date: String) = update { d -> d.withDay(date) { it.copy(stepsManual = false) } }

    fun addWorkout(date: String, w: Workout) = update { d -> d.withDay(date) { it.copy(workouts = it.workouts + w) } }

    fun removeWorkout(date: String, id: String): (() -> Unit)? {
        val list = _data.value.day(date).workouts
        val ix = list.indexOfFirst { it.id == id }
        if (ix < 0) return null
        val item = list[ix]
        update { d -> d.withDay(date) { day -> day.copy(workouts = day.workouts.filterNot { it.id == id }) } }
        return {
            update { d ->
                d.withDay(date) { day ->
                    day.copy(workouts = day.workouts.toMutableList().apply { add(ix.coerceAtMost(size), item) })
                }
            }
        }
    }

    /* ---------- import / export ---------- */

    fun exportJson(): String = _data.value.toJson().toString(1)

    /** Merges a backup or the web version's data. Returns a one-line summary. */
    fun importJson(text: String): String {
        val incoming = AppData.parse(text)
        val before = _data.value
        val after = before.mergedWith(incoming)
        val newDays = after.days.count { (k, v) -> !v.isEmpty && before.days[k]?.isEmpty != false }
        val newWeights = after.weights.size - before.weights.size
        update { after }
        val plan = if (before.profile == null && after.profile != null) ", and your plan" else ""
        return "Imported $newDays days and $newWeights weigh-ins$plan."
    }

    /* ---------- Health Connect steps ---------- */

    fun setStepsSync(on: Boolean) {
        prefs.edit().putBoolean(KEY_STEPS, on).apply()
        _settings.update { it.copy(stepsSync = on) }
    }

    fun setSleepSync(on: Boolean) {
        prefs.edit().putBoolean(KEY_SLEEP, on).apply()
        _settings.update { it.copy(sleepSync = on) }
    }

    /** Pulls the last two weeks of sleep into the days you woke up. Null when off, not allowed, or failed. */
    suspend fun syncSleep(context: Context): Int? {
        if (demo || !_settings.value.sleepSync) return null
        if (!SleepSource.granted(context)) return null
        val nights = runCatching { SleepSource.minutesByDay(context, 15) }.getOrNull() ?: return null
        update { d ->
            var x = d
            for ((date, min) in nights) if (x.day(date).sleepMin != min) x = x.withDay(date) { it.copy(sleepMin = min) }
            x
        }
        return nights[LocalDate.now().toString()]
    }

    /**
     * Pulls daily step totals for the last five weeks into days you haven't typed steps into.
     * Returns today's total, or null when sync is off, not allowed, or failed.
     */
    suspend fun syncSteps(context: Context, force: Boolean = false): Int? {
        if (demo || !_settings.value.stepsSync) return null
        val now = System.currentTimeMillis()
        if (!force && now - _settings.value.lastStepsSync < 2 * 60_000) return null
        if (!StepsSource.available(context) || !StepsSource.granted(context)) return null
        val totals = runCatching { StepsSource.dailyTotals(context, 35) }.getOrNull() ?: return null
        update { d ->
            var x = d
            for ((date, n) in totals) {
                val day = x.day(date)
                if (!day.stepsManual && day.steps != n && (n > 0 || day.steps > 0)) {
                    x = x.withDay(date) { it.copy(steps = n) }
                }
            }
            x
        }
        prefs.edit().putLong(KEY_LAST_STEPS, now).apply()
        _settings.update { it.copy(lastStepsSync = now) }
        return totals[LocalDate.now().toString()] ?: 0
    }

    private const val KEY_SLEEP = "sleepSync"
    private const val KEY_STEPS = "stepsSync"
    private const val KEY_LAST_STEPS = "lastStepsSync"
}
