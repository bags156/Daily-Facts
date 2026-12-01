package io.github.bags156.dailyfacts.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import io.github.bags156.dailyfacts.claude.Claude
import io.github.bags156.dailyfacts.claude.ClaudeTasks
import io.github.bags156.dailyfacts.claude.EstimateItem
import io.github.bags156.dailyfacts.data.ACTIVITIES
import io.github.bags156.dailyfacts.data.AppData
import io.github.bags156.dailyfacts.data.Day
import io.github.bags156.dailyfacts.data.Food
import io.github.bags156.dailyfacts.data.MEALS
import io.github.bags156.dailyfacts.data.Plan
import io.github.bags156.dailyfacts.data.Profile
import io.github.bags156.dailyfacts.data.Repository
import io.github.bags156.dailyfacts.data.Settings
import io.github.bags156.dailyfacts.data.Workout
import io.github.bags156.dailyfacts.data.autoMeal
import io.github.bags156.dailyfacts.data.exerciseKcal
import io.github.bags156.dailyfacts.data.newId
import io.github.bags156.dailyfacts.data.plan
import io.github.bags156.dailyfacts.data.recentFoods
import io.github.bags156.dailyfacts.data.trend
import io.github.bags156.dailyfacts.health.StepsSource
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

@Composable
fun TodayScreen(data: AppData) {
    val settings by Repository.settings.collectAsState()
    val p = data.profile ?: Profile()
    val date = Nav.day
    val key = date.toString()
    val day = data.day(key)
    val points = remember(data.weights) { trend(data.weights) }
    val weight = points.lastOrNull()?.avg ?: p.wt
    val pl = plan(p, weight)

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 120.dp),
    ) {
        item { DayLabel(p, pl, day, date, weight) }
        item { FoodPanel(key, day, data, settings.hasClaudeKey) }
        item { WaterPanel(key, day, p) }
        item { StepsPanel(key, day, p, settings) }
        item { ActivityPanel(key, day, pl.kg) }
        if (settings.hasClaudeKey) item { CheckInPanel(data, date) }
    }
}

/* ---------- the label ---------- */

@Composable
private fun DayLabel(p: Profile, pl: Plan, day: Day, date: LocalDate, weight: Double) {
    val c = LocalInk.current
    val avail = pl.budget + day.burned
    val left = avail - day.eaten
    Column(Modifier.fillMaxWidth().border(1.5.dp, c.ink).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Text("Daily Facts", fontSize = 44.sp, fontWeight = FontWeight.Black, lineHeight = 46.sp, letterSpacing = (-0.5).sp)
        Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            StepButton("‹", "Previous day") { Nav.day = Nav.day.minusDays(1) }
            Text(dayLabel(date), Modifier.weight(1f), textAlign = TextAlign.Center, fontWeight = FontWeight.Bold, maxLines = 1)
            StepButton("›", "Next day", enabled = date.isBefore(LocalDate.now())) { Nav.day = Nav.day.plusDays(1) }
        }
        Rule(10.dp)
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.Bottom) {
            Text(
                if (left < 0) "Calories over" else "Calories left",
                Modifier.weight(1f).padding(bottom = 10.dp),
                fontSize = 20.sp,
                fontWeight = FontWeight.Black,
                lineHeight = 22.sp,
            )
            Text(
                fmt(abs(left)),
                fontSize = 72.sp,
                fontWeight = FontWeight.Black,
                lineHeight = 72.sp,
                letterSpacing = (-2).sp,
                color = if (left < 0) c.cal else c.ink,
                maxLines = 1,
            )
        }
        CalorieBar(day, avail)
        Rule(5.dp)
        LabelRow(boldThen("Budget", ""), fmt(pl.budget), topRule = false)
        LabelRow(boldThen("", "Food"), if (day.eaten > 0) "− ${fmt(day.eaten)}" else "0", indent = true)
        LabelRow(boldThen("", "Exercise"), "+ ${fmt(day.burned)}", indent = true)
        Rule(5.dp)
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.End) {
            Text("% Daily goal", fontSize = 13.sp, fontWeight = FontWeight.Black)
        }
        LabelRow(boldThen("Protein", "  ${fmt(day.protein)} of ${pl.proteinG} g"), pct(day.protein, pl.proteinG), rightBold = true)
        LabelRow(boldThen("Water", "  ${fmt(day.water)} of ${p.water} oz"), pct(day.water, p.water), rightBold = true)
        LabelRow(boldThen("Steps", "  ${fmt(day.steps)} of ${fmt(p.steps)}"), pct(day.steps, p.steps), rightBold = true)
        Rule(5.dp)
        Fine(
            if (pl.held) {
                "Budget held at ${fmt(pl.floor)}, the usual floor without medical supervision. Workouts you log add their extra burn."
            } else {
                "Budget is ${fmt(pl.maintenance)} desk-job maintenance minus ${fmt(pl.deficit)} for about " +
                    "${paceText(pl.paceLb)} a week, at a ${f1(weight)} lb trend weight. It drops as you do. " +
                    "Workouts you log add their extra burn."
            },
            Modifier.padding(top = 8.dp, bottom = 4.dp),
        )
    }
}

@Composable
private fun mealShades(): List<Color> {
    val c = LocalInk.current
    return listOf(c.cal, c.cal.copy(alpha = 0.72f).compositeOver(c.bg), c.cal.copy(alpha = 0.5f).compositeOver(c.bg), c.cal.copy(alpha = 0.3f).compositeOver(c.bg))
}

@Composable
private fun CalorieBar(day: Day, avail: Int) {
    val c = LocalInk.current
    val shades = mealShades()
    val perMeal = MEALS.map { m -> day.food.filter { it.meal == m }.sumOf { it.kcal } }
    val total = max(avail, day.eaten).coerceAtLeast(1)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 8.dp).height(18.dp).background(c.soft)) {
        val full = maxWidth
        Row(Modifier.fillMaxSize()) {
            perMeal.forEachIndexed { i, k ->
                if (k > 0) Box(Modifier.fillMaxHeight().width(full * (k.toFloat() / total)).background(shades[i]))
            }
        }
        if (day.eaten > avail && avail > 0) {
            Box(Modifier.offset(x = full * (avail.toFloat() / total) - 1.5.dp).width(3.dp).fillMaxHeight().background(c.ink))
        }
    }
    val legend = buildAnnotatedString {
        var first = true
        perMeal.forEachIndexed { i, k ->
            if (k > 0) {
                if (!first) append("    ")
                withStyle(SpanStyle(color = shades[i])) { append("■ ") }
                append("${MEALS[i]} ${fmt(k)}")
                first = false
            }
        }
        if (first) append("No food logged yet")
    }
    Text(legend, fontSize = 13.sp, color = c.mute, lineHeight = 18.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
}

/* ---------- food ---------- */

private data class EstRow(val name: String, val kcal: String, val protein: Int)

@Composable
private fun FoodPanel(date: String, day: Day, data: AppData, hasClaude: Boolean) {
    val c = LocalInk.current
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("") }
    var kcal by rememberSaveable { mutableStateOf("") }
    var prot by rememberSaveable { mutableStateOf("") }
    var meal by rememberSaveable { mutableStateOf(LocalTime.now().let { autoMeal(it.hour, it.minute) }) }
    var est by remember { mutableStateOf<List<EstRow>?>(null) }
    var estNote by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val recents = remember(data.days) { recentFoods(data.days) }

    fun runEstimate() {
        val text = name.trim()
        if (text.isEmpty() || busy) return
        busy = true
        error = null
        scope.launch {
            runCatching { ClaudeTasks.estimate(text) }
                .onSuccess { e ->
                    est = e.items.map { EstRow(it.name, it.kcal.toString(), it.protein) }
                    estNote = e.note
                }
                .onFailure {
                    est = null
                    error = if (it.message == "no estimate") {
                        "Couldn't estimate that. Try describing the portion, or type the calories."
                    } else {
                        Claude.friendly(it)
                    }
                }
            busy = false
        }
    }

    fun add() {
        val n = name.trim()
        val k = kcal.toIntOrNull()
        when {
            n.isEmpty() -> error = "Type what you ate first."
            k == null || k !in 0..5000 -> {
                if (hasClaude) runEstimate() else error = "Enter the calories, or add a Claude key under Plan to estimate them."
            }
            else -> {
                Repository.addFood(date, listOf(Food(newId(), n.take(120), k, prot.toIntOrNull()?.coerceIn(0, 300) ?: 0, meal)))
                name = ""
                kcal = ""
                prot = ""
                error = null
            }
        }
    }

    Panel("Log food") {
        Field(
            name, { name = it.take(160) }, "What did you eat?", Modifier.fillMaxWidth(),
            placeholder = "2 eggs, toast with butter, coffee", imeAction = ImeAction.Next,
        )
        SpacedRow(Modifier.padding(top = 8.dp)) {
            Field(kcal, { v -> kcal = v.filter { it.isDigit() }.take(4) }, "Calories", Modifier.weight(1f), number = true, imeAction = ImeAction.Next)
            Field(prot, { v -> prot = v.filter { it.isDigit() }.take(3) }, "Protein, g", Modifier.weight(1f), number = true, onDone = { add() })
        }
        Choices(MEALS, MEALS.indexOf(meal), { meal = MEALS[it] }, Modifier.padding(top = 10.dp))
        SpacedRow(Modifier.padding(top = 10.dp)) {
            InkButton("Add", onClick = { add() })
            if (hasClaude) InkButton(if (busy) "Estimating…" else "Estimate with Claude", onClick = { runEstimate() }, ghost = true, enabled = !busy)
        }
        error?.let { Text(it, color = c.cal, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }

        est?.let { rows ->
            Column(Modifier.fillMaxWidth().padding(top = 12.dp).border(1.5.dp, c.ink).background(c.soft).padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Claude's estimate", fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
                    Text("${fmt(rows.sumOf { it.kcal.toIntOrNull() ?: 0 })} cal · ${fmt(rows.sumOf { it.protein })} g", fontSize = 14.sp)
                }
                rows.forEachIndexed { i, r ->
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(r.name, Modifier.weight(1f).padding(end = 8.dp), fontSize = 15.sp)
                        OutlinedTextField(
                            value = r.kcal,
                            onValueChange = { v -> est = rows.toMutableList().also { l -> l[i] = r.copy(kcal = v.filter { it.isDigit() }.take(4)) } },
                            modifier = Modifier.width(92.dp),
                            singleLine = true,
                            shape = RectangleShape,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                        Text("${r.protein} g", color = c.mute, textAlign = TextAlign.End, modifier = Modifier.width(52.dp))
                        Box(
                            Modifier.size(44.dp).clickable(onClickLabel = "Drop ${r.name}", role = Role.Button) {
                                val next = rows.filterIndexed { j, _ -> j != i }
                                est = next.ifEmpty { null }
                            },
                            contentAlignment = Alignment.Center,
                        ) { Text("×", fontSize = 22.sp, color = c.mute) }
                    }
                }
                if (estNote.isNotBlank()) Fine("$estNote Edit any calories before adding.", Modifier.padding(top = 8.dp))
                SpacedRow(Modifier.padding(top = 10.dp)) {
                    InkButton("Add to $meal", onClick = {
                        Repository.addFood(date, rows.map { Food(newId(), it.name, it.kcal.toIntOrNull() ?: 0, it.protein, meal, est = true) })
                        est = null
                        name = ""
                        kcal = ""
                        prot = ""
                    })
                    InkButton("Discard", onClick = { est = null }, ghost = true)
                }
            }
        }

        if (recents.isNotEmpty()) {
            LazyRow(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(recents) { f ->
                    Box(
                        Modifier
                            .heightIn(min = 44.dp)
                            .border(1.5.dp, c.edge)
                            .clickable(onClickLabel = "Add ${f.name} to $meal", role = Role.Button) {
                                Repository.addFood(date, listOf(f.copy(id = newId(), meal = meal)))
                                Toasts.show("Added ${f.name} to $meal")
                            }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            buildAnnotatedString {
                                append(f.name)
                                withStyle(SpanStyle(color = c.mute)) { append("  ${fmt(f.kcal)}") }
                            },
                            maxLines = 1,
                            fontSize = 15.sp,
                        )
                    }
                }
            }
        }

        if (day.food.isEmpty()) {
            Text(
                "Nothing logged for this day yet. Type what you ate above" + if (recents.isNotEmpty()) ", or tap a recent item." else ".",
                color = c.mute,
                modifier = Modifier.padding(top = 14.dp),
            )
        }
        MEALS.forEach { m ->
            val xs = day.food.filter { it.meal == m }
            if (xs.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp)) {
                    Text(m, fontWeight = FontWeight.Black, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Text("${fmt(xs.sumOf { it.kcal })} cal", fontSize = 15.sp)
                }
                xs.forEach { f ->
                    ItemRow(
                        name = buildAnnotatedString {
                            append(f.name)
                            if (f.est) withStyle(SpanStyle(color = c.mute, fontSize = 13.sp)) { append("  est.") }
                        },
                        value = fmt(f.kcal),
                        detail = "${f.protein} g",
                        removeLabel = "Remove ${f.name}",
                    ) {
                        Repository.removeFood(date, f.id)?.let { undo -> Toasts.show("Removed ${f.name}", undo) }
                    }
                }
            }
        }
    }
}

/* ---------- water ---------- */

@Composable
private fun WaterPanel(date: String, day: Day, p: Profile) {
    val c = LocalInk.current
    val cup = p.cup.coerceAtLeast(1)
    val goalCups = max(1, ceil(p.water / cup.toDouble()).toInt())
    val full = day.water / cup
    val shown = max(goalCups, full)
    Panel("Water") {
        (0 until shown).chunked(8).forEach { row ->
            Row(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { i ->
                    Cup(filled = i < full, extra = i >= goalCups, label = if (i < full) "Empty cup ${i + 1}" else "Fill cup ${i + 1}") {
                        Repository.setWater(date, if (i == full - 1) i * cup else (i + 1) * cup)
                    }
                }
            }
        }
        SpacedRow(Modifier.padding(top = 4.dp)) {
            InkButton("− Cup", onClick = { Repository.setWater(date, max(0, day.water - cup)) }, ghost = true)
            InkButton("+ Cup", onClick = { Repository.setWater(date, day.water + cup) })
            Text("${fmt(day.water)} of ${p.water} oz", color = c.mute)
        }
    }
}

@Composable
private fun Cup(filled: Boolean, extra: Boolean, label: String, onClick: () -> Unit) {
    val c = LocalInk.current
    val level by animateFloatAsState(if (filled) 1f else 0f, label = "cup")
    Canvas(
        Modifier
            .size(width = 38.dp, height = 52.dp)
            .clickable(onClickLabel = label, role = Role.Button, onClick = onClick),
    ) {
        val w = size.width
        val h = size.height
        val glass = Path().apply {
            moveTo(w * 0.08f, h * 0.05f)
            lineTo(w * 0.92f, h * 0.05f)
            lineTo(w * 0.80f, h * 0.95f)
            lineTo(w * 0.20f, h * 0.95f)
            close()
        }
        if (level > 0f) {
            val bottom = h * 0.95f
            val top = bottom - (bottom - h * 0.28f) * level
            clipPath(glass) { drawRect(c.h2o, topLeft = Offset(0f, top), size = Size(w, bottom - top)) }
        }
        drawPath(glass, color = if (extra) c.h2o else c.ink, style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round))
    }
}

/* ---------- steps ---------- */

@Composable
private fun StepsPanel(date: String, day: Day, p: Profile, settings: Settings) {
    val c = LocalInk.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember(date, day.steps) { mutableStateOf(if (day.steps > 0) day.steps.toString() else "") }
    val status = remember { runCatching { StepsSource.sdkStatus(context) }.getOrDefault(HealthConnectClient.SDK_UNAVAILABLE) }
    var granted by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(settings.stepsSync) { granted = StepsSource.granted(context) }
    val launcher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { got ->
        if (StepsSource.permission in got) {
            Repository.setStepsSync(true)
            granted = true
            scope.launch {
                val n = Repository.syncSteps(context, force = true)
                Toasts.show(if (n == null) "Couldn't read steps from Health Connect" else "Steps now fill in from Health Connect")
            }
        } else {
            Toasts.show("Step access wasn't allowed")
        }
    }

    fun save() {
        text.toIntOrNull()?.let { Repository.setSteps(date, it) }
    }

    Panel("Steps") {
        SpacedRow {
            Field(text, { v -> text = v.filter { it.isDigit() }.take(6) }, "Steps", Modifier.weight(1f), number = true, onDone = { save() })
            InkButton("Save", onClick = { save() })
            InkButton("+1,000", onClick = { Repository.setSteps(date, day.steps + 1000) }, ghost = true)
        }
        Meter(if (p.steps > 0) day.steps / p.steps.toFloat() else 0f, modifier = Modifier.padding(top = 12.dp))
        val connected = settings.stepsSync && granted == true
        when {
            connected -> {
                val ago = if (settings.lastStepsSync > 0) {
                    val mins = (System.currentTimeMillis() - settings.lastStepsSync) / 60_000
                    if (mins < 1) "just now" else if (mins < 60) "$mins min ago" else "${mins / 60} h ago"
                } else {
                    "not yet"
                }
                Fine(
                    if (day.stepsManual) "You typed this day's steps, so Health Connect leaves them alone."
                    else "Filled in from Health Connect. Last read $ago.",
                    Modifier.padding(top = 10.dp),
                )
                SpacedRow(Modifier.padding(top = 8.dp)) {
                    InkButton("Sync now", ghost = true, onClick = {
                        scope.launch {
                            val n = Repository.syncSteps(context, force = true)
                            Toasts.show(if (n == null) "Couldn't read Health Connect" else "Steps updated")
                        }
                    })
                    if (day.stepsManual) {
                        InkButton("Use Health Connect", ghost = true, onClick = {
                            Repository.useHealthConnectSteps(date)
                            scope.launch { Repository.syncSteps(context, force = true) }
                        })
                    }
                }
            }
            status == HealthConnectClient.SDK_AVAILABLE -> {
                Fine(
                    if (settings.stepsSync) "Health Connect access was removed. Reconnect to keep steps filling in."
                    else "Steps can fill in by themselves from Health Connect: your ring's app or your phone's pedometer writes them there, and this reads the daily total.",
                    Modifier.padding(top = 10.dp),
                )
                InkButton("Connect Health Connect", onClick = { launcher.launch(setOf(StepsSource.permission)) }, modifier = Modifier.padding(top = 8.dp))
            }
            status == HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED ->
                Fine("Health Connect needs an update from the Play Store before steps can fill in.", Modifier.padding(top = 10.dp))
            else -> Fine("Health Connect isn't available on this phone, so type steps in.", Modifier.padding(top = 10.dp), color = c.mute)
        }
    }
}

/* ---------- activity ---------- */

@Composable
private fun ActivityPanel(date: String, day: Day, kg: Double) {
    val c = LocalInk.current
    var idx by rememberSaveable { mutableIntStateOf(1) }
    var mins by rememberSaveable { mutableStateOf("30") }
    var open by remember { mutableStateOf(false) }
    val m = mins.toIntOrNull() ?: 0
    val type = ACTIVITIES[idx.coerceIn(0, ACTIVITIES.lastIndex)]
    val kcal = exerciseKcal(type.met, kg, m)
    Panel("Activity") {
        Box {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .border(1.5.dp, c.ink)
                    .clickable(onClickLabel = "Choose activity", role = Role.DropdownList) { open = true }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(type.name, Modifier.weight(1f), fontSize = 16.sp)
                Text("▾", fontSize = 16.sp)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                ACTIVITIES.forEachIndexed { i, a ->
                    DropdownMenuItem(text = { Text(a.name) }, onClick = {
                        idx = i
                        open = false
                    })
                }
            }
        }
        SpacedRow(Modifier.padding(top = 10.dp)) {
            Field(mins, { v -> mins = v.filter { it.isDigit() }.take(3) }, "Minutes", Modifier.width(120.dp), number = true)
            InkButton(if (m > 0) "Add · ${fmt(kcal)} cal" else "Add", enabled = m in 1..600, onClick = {
                Repository.addWorkout(date, Workout(newId(), type.name, m, kcal))
            })
        }
        Fine("Counts only the burn above resting. Your budget already covers resting.", Modifier.padding(top = 8.dp))
        day.workouts.forEach { w ->
            ItemRow(
                name = buildAnnotatedString { append("${w.name}, ${w.minutes} min") },
                value = "${fmt(w.kcal)} cal",
                detail = null,
                removeLabel = "Remove ${w.name}",
            ) {
                Repository.removeWorkout(date, w.id)?.let { undo -> Toasts.show("Removed ${w.name}", undo) }
            }
        }
    }
}

/* ---------- check in ---------- */

@Composable
private fun CheckInPanel(data: AppData, date: LocalDate) {
    val scope = rememberCoroutineScope()
    var note by remember(date) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    Panel("Check in") {
        Fine("Claude reads this day's numbers and gives you one honest observation and one next step.")
        InkButton(
            if (busy) "Thinking…" else "How's this day going?",
            ghost = true,
            enabled = !busy,
            modifier = Modifier.padding(top = 10.dp),
            onClick = {
                busy = true
                scope.launch {
                    note = runCatching { ClaudeTasks.checkIn(data, date) }.getOrElse { Claude.friendly(it) }
                    busy = false
                }
            },
        )
        if (note.isNotBlank()) Text(note, fontSize = 17.sp, lineHeight = 25.sp, modifier = Modifier.padding(top = 12.dp))
    }
}
