package io.github.bags156.dailyfacts.ui

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

fun fmt(n: Int): String = String.format(Locale.US, "%,d", n)
fun fmt(n: Double): String = fmt(n.roundToInt())
fun f1(n: Double): String = String.format(Locale.US, "%.1f", n)
fun pct(v: Int, goal: Int): String = if (goal > 0) "${(v * 100.0 / goal).roundToInt()}%" else "—"

private val DAY = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)
private val SHORT = DateTimeFormatter.ofPattern("MMM d", Locale.US)
private val MONTH = DateTimeFormatter.ofPattern("MMM yyyy", Locale.US)

fun dayLabel(d: LocalDate): String {
    val t = LocalDate.now()
    val w = d.format(DAY)
    return when (d) {
        t -> "Today · $w"
        t.minusDays(1) -> "Yesterday · $w"
        else -> w
    }
}

fun shortDate(d: String): String = runCatching { LocalDate.parse(d).format(SHORT) }.getOrDefault(d)
fun longDate(d: String): String = runCatching { LocalDate.parse(d).format(DAY) }.getOrDefault(d)
fun monthYear(d: LocalDate): String = d.format(MONTH)

fun paceText(lb: Double): String = when {
    lb >= 1.45 -> "1½ lb"
    lb >= 0.95 -> "1 lb"
    lb >= 0.45 -> "½ lb"
    else -> "${f1(lb)} lb"
}
