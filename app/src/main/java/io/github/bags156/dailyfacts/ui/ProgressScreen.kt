package io.github.bags156.dailyfacts.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bags156.dailyfacts.data.AppData
import io.github.bags156.dailyfacts.data.Day
import io.github.bags156.dailyfacts.data.Profile
import io.github.bags156.dailyfacts.data.Repository
import io.github.bags156.dailyfacts.data.TrendPoint
import io.github.bags156.dailyfacts.data.plan
import io.github.bags156.dailyfacts.data.recentRate
import io.github.bags156.dailyfacts.data.trend
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

@Composable
fun ProgressScreen(data: AppData) {
    val c = LocalInk.current
    val p = data.profile ?: Profile()
    val t = remember(data.weights) { trend(data.weights) }
    val start = t.firstOrNull()?.lb ?: p.wt
    val now = t.lastOrNull()?.avg ?: p.wt
    val rate = recentRate(t)
    val today = LocalDate.now()

    val summary = when {
        t.isEmpty() -> "Weigh in a few mornings a week, same scale, before breakfast. The line averages 7 days, so daily swings wash out."
        now <= p.goal -> "You're at your goal weight. Set a new goal, or a slower pace to ease into maintenance, under Plan."
        rate != null && rate > 0.05 -> {
            val down = if (start > now) "Down ${f1(start - now)} lb since ${shortDate(t.first().date)}. " else ""
            val weeks = (now - p.goal) / rate
            val eta = today.plusDays((weeks * 7).roundToLong())
            down + "At your recent pace you'd reach ${p.goal.toInt()} lb around ${monthYear(eta)}." +
                if (rate > 2) " That's faster than the plan; early weeks often include water weight." else ""
        }
        t.size < 3 -> "Keep logging. A trend needs about a week of weigh-ins."
        else -> "The trend is flat over the last couple of weeks. Check that logged calories stay near the budget; portions tend to creep."
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 120.dp)) {
        item {
            ScreenTitle("Progress")
            Text(summary, color = c.mute, fontSize = 16.sp, lineHeight = 22.sp, modifier = Modifier.padding(top = 6.dp, bottom = 16.dp))
            WeighIn()
        }
        item {
            val lost = start - now
            Tiles(
                listOf(
                    f1(start) to "Starting lb",
                    f1(now) to "Now, 7-day avg",
                    f1(abs(lost)) to if (lost >= 0) "lb lost" else "lb gained",
                    f1(max(0.0, now - p.goal)) to "lb to goal",
                    (rate?.let { f1(it) } ?: "—") to "lb a week, recent",
                ),
            )
        }
        item {
            WeightChart(t.filter { it.date >= today.minusDays(120).toString() }, p.goal)
            Fine("Dots are single weigh-ins; the line is the 7-day average.", Modifier.padding(top = 6.dp))
        }
        item { Habits(data, p, now) }
        item {
            Panel("Weigh-ins") {
                if (t.isEmpty()) Text("No weigh-ins yet.", color = c.mute)
                t.asReversed().take(14).forEach { pt ->
                    ItemRow(
                        name = buildAnnotatedString { append(longDate(pt.date)) },
                        value = f1(pt.lb),
                        detail = f1(pt.avg),
                        removeLabel = "Remove weigh-in for ${longDate(pt.date)}",
                    ) {
                        Repository.removeWeight(pt.date)?.let { undo -> Toasts.show("Removed weigh-in for ${shortDate(pt.date)}", undo) }
                    }
                }
                if (t.isNotEmpty()) Fine("Weight, then the 7-day average.", Modifier.padding(top = 6.dp))
            }
        }
    }
}

@Composable
private fun WeighIn() {
    var text by rememberSaveable { mutableStateOf("") }
    var date by remember { mutableStateOf(LocalDate.now()) }
    fun log() {
        val lb = text.toDoubleOrNull()
        if (lb != null && lb in 80.0..700.0) {
            Repository.logWeight(date.toString(), lb)
            Toasts.show("Logged ${f1(lb)} lb for ${shortDate(date.toString())}")
            text = ""
        }
    }
    SpacedRow {
        Field(
            text, { v -> text = v.filter { it.isDigit() || it == '.' }.take(5) }, "Weight, lb", Modifier.weight(1f),
            decimal = true, imeAction = ImeAction.Done, onDone = { log() },
        )
        InkButton("Log weigh-in", onClick = { log() })
    }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        StepButton("‹", "Earlier day") { date = date.minusDays(1) }
        Text(dayLabel(date), Modifier.weight(1f), textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
        StepButton("›", "Later day", enabled = date.isBefore(LocalDate.now())) { date = date.plusDays(1) }
    }
}

@Composable
private fun Tiles(tiles: List<Pair<String, String>>) {
    val c = LocalInk.current
    Column(Modifier.padding(top = 12.dp)) {
        Rule(5.dp)
        tiles.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { (big, small) ->
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(big, fontSize = 28.sp, fontWeight = FontWeight.Black, lineHeight = 32.sp, maxLines = 1, modifier = Modifier.padding(top = 8.dp))
                        Text(small, fontSize = 13.sp, color = c.mute, maxLines = 1, modifier = Modifier.padding(bottom = 8.dp))
                        Rule()
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun WeightChart(pts: List<TrendPoint>, goal: Double) {
    val c = LocalInk.current
    val tm = rememberTextMeasurer()
    if (pts.isEmpty()) {
        Box(Modifier.fillMaxWidth().padding(top = 16.dp).height(180.dp).background(c.soft), contentAlignment = Alignment.Center) {
            Text("Log a weigh-in to start your trend line", color = c.mute)
        }
        return
    }
    Canvas(Modifier.fillMaxWidth().padding(top = 16.dp).height(260.dp)) {
        val label = TextStyle(color = c.mute, fontSize = 12.sp)
        val l = 38.dp.toPx()
        val r = 64.dp.toPx()
        val top = 16.dp.toPx()
        val b = 24.dp.toPx()
        var lo = pts.minOf { min(it.lb, it.avg) }
        var hi = pts.maxOf { max(it.lb, it.avg) }
        val showGoal = lo - goal <= 12
        if (showGoal) lo = min(lo, goal)
        lo = floor(lo - 1)
        hi = ceil(hi + 1)
        if (hi - lo < 6) hi = lo + 6
        val d0 = LocalDate.parse(pts.first().date).toEpochDay()
        val d1 = max(LocalDate.parse(pts.last().date).toEpochDay(), d0 + 6)
        val inset = 12.dp.toPx()
        fun x(d: String) = l + inset + (LocalDate.parse(d).toEpochDay() - d0).toFloat() / (d1 - d0) * (size.width - l - r - inset)
        fun y(v: Double) = (top + (hi - v) / (hi - lo) * (size.height - top - b)).toFloat()
        val step = listOf(1, 2, 5, 10, 20, 50).firstOrNull { (hi - lo) / it <= 5 } ?: 100
        var v = ceil(lo / step) * step
        while (v <= hi) {
            drawLine(c.edge, Offset(l, y(v)), Offset(size.width - r, y(v)), 1.dp.toPx())
            val m = tm.measure(v.toInt().toString(), label)
            drawText(m, topLeft = Offset(l - 6.dp.toPx() - m.size.width, y(v) - m.size.height / 2f))
            v += step
        }
        if (showGoal) {
            drawLine(
                c.cal, Offset(l, y(goal)), Offset(size.width - r, y(goal)), 2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)),
            )
            val m = tm.measure("Goal ${goal.toInt()}", label.copy(color = c.cal))
            drawText(m, topLeft = Offset(size.width - r - m.size.width, y(goal) + 4.dp.toPx()))
        }
        val first = tm.measure(shortDate(pts.first().date), label)
        drawText(first, topLeft = Offset(l, size.height - first.size.height))
        if (pts.last().date != pts.first().date) {
            val last = tm.measure(shortDate(pts.last().date), label)
            drawText(last, topLeft = Offset(size.width - r - last.size.width, size.height - last.size.height))
        }
        pts.forEach { drawCircle(c.mute.copy(alpha = 0.55f), 3.5.dp.toPx(), Offset(x(it.date), y(it.lb))) }
        val path = Path()
        pts.forEachIndexed { i, pt -> if (i == 0) path.moveTo(x(pt.date), y(pt.avg)) else path.lineTo(x(pt.date), y(pt.avg)) }
        drawPath(path, c.ink, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        val end = pts.last()
        drawCircle(c.ink, 6.dp.toPx(), Offset(x(end.date), y(end.avg)))
        val m = tm.measure("${f1(end.avg)} lb", label.copy(color = c.ink, fontWeight = FontWeight.Bold, fontSize = 13.sp))
        drawText(m, topLeft = Offset(min(x(end.date) + 10.dp.toPx(), size.width - m.size.width), y(end.avg) - m.size.height - 4.dp.toPx()))
    }
}

@Composable
private fun Habits(data: AppData, p: Profile, weight: Double) {
    val c = LocalInk.current
    val pl = plan(p, weight)
    val today = LocalDate.now()
    val dates = (27 downTo 0).map { today.minusDays(it.toLong()).toString() }
    fun d(k: String): Day = data.day(k)
    val rows = listOf(
        Triple("Calories within budget", c.cal) { k: String -> d(k).let { if (it.food.isEmpty()) null else it.eaten <= pl.budget + it.burned } },
        Triple("Water goal", c.h2o) { k: String -> d(k).let { if (it.waterTotal == 0) null else it.waterTotal >= p.water } },
        Triple("Step goal", c.ink) { k: String -> d(k).let { if (it.steps == 0) null else it.steps >= p.steps } },
    )
    val week = (0..6).map { d(today.minusDays(it.toLong()).toString()) }.filter { it.food.isNotEmpty() }
    Panel("Last 4 weeks") {
        Text(
            if (week.isEmpty()) "No food logged in the last 7 days yet."
            else "Last 7 days, ${week.size} logged: average ${fmt(week.sumOf { it.eaten } / week.size)} cal, " +
                "${fmt(week.sumOf { it.protein } / week.size)} g protein, ${fmt(week.sumOf { it.waterTotal } / week.size)} oz water, " +
                "${fmt(week.sumOf { it.steps } / week.size)} steps.",
            color = c.mute,
            fontSize = 15.sp,
            lineHeight = 21.sp,
        )
        rows.forEach { (label, color, met) ->
            val v = dates.map(met)
            Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp)) {
                Text(label, fontWeight = FontWeight.Black, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Text("${v.count { it == true }} of 28 days", color = c.mute, fontSize = 14.sp)
            }
            Row(Modifier.fillMaxWidth().height(22.dp)) {
                v.forEach { hit ->
                    val cell = Modifier.weight(1f).height(22.dp).padding(horizontal = 1.dp)
                    when (hit) {
                        true -> Box(cell.background(color))
                        false -> Box(cell.border(1.5.dp, c.ink))
                        null -> Box(cell.background(c.soft))
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text(shortDate(dates.first()), fontSize = 13.sp, color = c.mute, modifier = Modifier.weight(1f))
            Text("Today", fontSize = 13.sp, color = c.mute)
        }
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Key(c.ink, filled = true, "Goal met")
            Key(c.ink, filled = false, "Logged, missed")
            Key(c.soft, filled = true, "Nothing logged")
        }
    }
}

@Composable
private fun Key(color: Color, filled: Boolean, label: String) {
    val c = LocalInk.current
    Row(Modifier.padding(end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .padding(end = 6.dp)
                .size(12.dp)
                .then(if (filled) Modifier.background(color) else Modifier.border(1.5.dp, c.ink)),
        )
        Text(label, fontSize = 13.sp, color = c.mute)
    }
}
