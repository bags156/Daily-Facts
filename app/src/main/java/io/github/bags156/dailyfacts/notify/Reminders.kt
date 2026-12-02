package io.github.bags156.dailyfacts.notify

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.bags156.dailyfacts.MainActivity
import io.github.bags156.dailyfacts.R
import io.github.bags156.dailyfacts.data.Profile
import io.github.bags156.dailyfacts.data.Repository
import io.github.bags156.dailyfacts.data.plan
import io.github.bags156.dailyfacts.data.trend
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/** One reminder: which meal, its key, and the default time (minutes after midnight). */
data class MealSlot(val meal: String, val key: String, val defaultMinutes: Int, val requestCode: Int)

/**
 * Meal-time reminders. Each fires once a day at its time (Android may shift it by a few minutes to save
 * battery) and only if that meal isn't logged yet today. Tapping opens Today with that meal selected.
 */
object Reminders {
    val SLOTS = listOf(
        MealSlot("Breakfast", "b", 8 * 60, 401),
        MealSlot("Lunch", "l", 12 * 60 + 30, 402),
        MealSlot("Dinner", "d", 18 * 60 + 30, 403),
    )
    const val ACTION = "io.github.bags156.dailyfacts.REMIND"
    const val EXTRA_MEAL = "meal"
    private const val CHANNEL = "meals"

    private fun prefs(c: Context): SharedPreferences = c.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun isOn(c: Context, s: MealSlot) = prefs(c).getBoolean("rem_${s.key}_on", false)
    fun minutes(c: Context, s: MealSlot) = prefs(c).getInt("rem_${s.key}_t", s.defaultMinutes)

    fun set(c: Context, s: MealSlot, on: Boolean, minutes: Int = minutes(c, s)) {
        prefs(c).edit().putBoolean("rem_${s.key}_on", on).putInt("rem_${s.key}_t", minutes).apply()
        schedule(c, s)
    }

    fun timeLabel(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        val h12 = if (h % 12 == 0) 12 else h % 12
        return String.format(Locale.US, "%d:%02d %s", h12, m, if (h < 12) "AM" else "PM")
    }

    fun canNotify(c: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(c, "android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED

    /** Notifications allowed for the app, and the "Meal reminders" category not turned off. */
    fun appNotificationsOn(c: Context): Boolean = NotificationManagerCompat.from(c).areNotificationsEnabled()

    fun channelOn(c: Context): Boolean =
        c.getSystemService(NotificationManager::class.java)?.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    /** Battery optimization lets OxygenOS hold alarms back; exempting the app keeps reminders on time. */
    fun batteryUnrestricted(c: Context): Boolean =
        c.getSystemService(android.os.PowerManager::class.java)?.isIgnoringBatteryOptimizations(c.packageName) ?: true

    /** What happened the last time a reminder went off. */
    enum class Outcome(val code: String) { Shown("shown"), Logged("logged"), Blocked("blocked"), Late("late") }

    data class Last(val at: LocalDateTime, val outcome: Outcome)

    private fun record(c: Context, s: MealSlot, o: Outcome) {
        prefs(c).edit().putString("rem_${s.key}_last", "${LocalDateTime.now()}|${o.code}").apply()
        android.util.Log.i("DailyFacts", "reminder ${s.meal}: ${o.code}")
    }

    fun last(c: Context, s: MealSlot): Last? {
        val v = prefs(c).getString("rem_${s.key}_last", null) ?: return null
        val at = runCatching { LocalDateTime.parse(v.substringBefore('|')) }.getOrNull() ?: return null
        val o = Outcome.entries.firstOrNull { it.code == v.substringAfter('|') } ?: return null
        return Last(at, o)
    }

    /** When this reminder goes off next, or null when it's off. */
    fun next(c: Context, s: MealSlot): LocalDateTime? {
        if (!isOn(c, s)) return null
        val m = minutes(c, s)
        val at = LocalDate.now().atTime(m / 60, m % 60)
        return if (at.isAfter(LocalDateTime.now().plusSeconds(30))) at else at.plusDays(1)
    }

    /** A reminder right now for the next meal, to check that notifications get through. */
    fun test(c: Context) {
        val s = SLOTS.minByOrNull { next(c, it) ?: LocalDateTime.MAX } ?: SLOTS.first()
        show(c, s, force = true)
    }

    fun scheduleAll(c: Context) = SLOTS.forEach { schedule(c, it) }

    private fun pending(c: Context, s: MealSlot): PendingIntent =
        PendingIntent.getBroadcast(
            c, s.requestCode,
            Intent(c, ReminderReceiver::class.java).setAction(ACTION).putExtra("slot", s.key),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /** Sets the next alarm for this meal (today if its time hasn't passed, otherwise tomorrow), or clears it. */
    fun schedule(c: Context, s: MealSlot) {
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        val pi = pending(c, s)
        am.cancel(pi)
        if (!isOn(c, s)) return
        val m = minutes(c, s)
        val now = LocalDateTime.now()
        var at = LocalDate.now().atTime(m / 60, m % 60)
        if (!at.isAfter(now.plusSeconds(30))) at = at.plusDays(1)
        val ms = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        // Exact, so battery savers can't push a lunch reminder to mid-afternoon.
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi)
    }

    /** The alarm went off: remind only if the meal isn't logged, then set tomorrow's. */
    fun fire(c: Context, key: String, force: Boolean = false) {
        val s = SLOTS.firstOrNull { it.key == key } ?: return
        try {
            val m = minutes(c, s)
            val late = LocalDateTime.now().isAfter(LocalDate.now().atTime(m / 60, m % 60).plusHours(3))
            when {
                force -> show(c, s, true)
                !isOn(c, s) -> Unit
                late -> record(c, s, Outcome.Late)
                else -> show(c, s, false)
            }
        } finally {
            schedule(c, s)
        }
    }

    private fun show(c: Context, s: MealSlot, force: Boolean) {
        val data = Repository.data.value
        val today = data.day(LocalDate.now().toString())
        if (!force && today.food.any { it.meal == s.meal }) {
            record(c, s, Outcome.Logged)
            return
        }
        ensureChannel(c)
        if (!canNotify(c) || !appNotificationsOn(c) || !channelOn(c)) {
            if (!force) record(c, s, Outcome.Blocked)
            return
        }
        val p = data.profile ?: Profile()
        val pl = plan(p, trend(data.weights).lastOrNull()?.avg ?: p.wt)
        val left = pl.budget + today.burned - today.eaten
        val proteinLeft = (pl.proteinG - today.protein).coerceAtLeast(0)
        val f = { n: Int -> String.format(Locale.US, "%,d", n) }
        val body = if (left >= 0) {
            "${f(left)} calories and $proteinLeft g protein left today. Tap to log ${s.meal.lowercase()}."
        } else {
            "You're ${f(-left)} calories over today. Tap to log ${s.meal.lowercase()} anyway; it keeps the week accurate."
        }
        val open = PendingIntent.getActivity(
            c, s.requestCode,
            Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra(EXTRA_MEAL, s.meal),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_meal)
            .setContentTitle("${s.meal} time")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        runCatching { NotificationManagerCompat.from(c).notify(s.requestCode, n) }
            .onSuccess { if (!force) record(c, s, Outcome.Shown) else android.util.Log.i("DailyFacts", "reminder ${s.meal}: test shown") }
            .onFailure {
                android.util.Log.e("DailyFacts", "reminder ${s.meal}: couldn't show", it)
                if (!force) record(c, s, Outcome.Blocked)
            }
    }

    fun ensureChannel(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Meal reminders", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "A nudge at meal times when that meal isn't logged yet"
                },
            )
        }
    }
}

/** Alarm, reboot, clock change or app update: show a reminder or set the alarms again. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Reminders.ACTION -> intent.getStringExtra("slot")?.let { Reminders.fire(context, it) }
            else -> Reminders.scheduleAll(context)
        }
    }
}
