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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import io.github.bags156.dailyfacts.ai.AiState
import io.github.bags156.dailyfacts.ai.LocalAi
import io.github.bags156.dailyfacts.data.ACTIVITIES
import io.github.bags156.dailyfacts.data.AppData
import io.github.bags156.dailyfacts.data.Day
import io.github.bags156.dailyfacts.data.Food
import io.github.bags156.dailyfacts.data.MEALS
import io.github.bags156.dailyfacts.data.NUTRIENT_BY_KEY
import io.github.bags156.dailyfacts.data.Plan
import io.github.bags156.dailyfacts.data.Profile
import io.github.bags156.dailyfacts.data.Repository
import io.github.bags156.dailyfacts.data.Settings
import io.github.bags156.dailyfacts.data.Workout
import io.github.bags156.dailyfacts.data.autoMeal
import io.github.bags156.dailyfacts.data.exerciseKcal
import io.github.bags156.dailyfacts.data.formatAmount
import io.github.bags156.dailyfacts.data.newId
import io.github.bags156.dailyfacts.data.nutrientTotals
import io.github.bags156.dailyfacts.data.percentOf
import io.github.bags156.dailyfacts.data.plan
import io.github.bags156.dailyfacts.data.recentFoods
import io.github.bags156.dailyfacts.data.targets
import io.github.bags156.dailyfacts.data.trend
import io.github.bags156.dailyfacts.food.BarcodeResult
import io.github.bags156.dailyfacts.food.Barcodes
import io.github.bags156.dailyfacts.food.Lookup
import io.github.bags156.dailyfacts.food.LookupItem
import io.github.bags156.dailyfacts.food.LookupResult
import io.github.bags156.dailyfacts.food.Product
import io.github.bags156.dailyfacts.health.StepsSource
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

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
        item { FoodPanel(key, day, data) }
        item { WaterPanel(key, day, p) }
        item { StepsPanel(key, day, p, settings) }
        item { ActivityPanel(key, day, pl.kg) }
    }
}

/* ---------- the label ---------- */

@Composable
private fun DayLabel(p: Profile, pl: Plan, day: Day, date: LocalDate, weight: Double) {
    val c = LocalInk.current
    val avail = pl.budget + day.burned
    val left = avail - day.eaten
    val totals = nutrientTotals(day.food)
    val tg = targets(p, pl)
    // Nothing looked up yet today: say so rather than showing zeros.
    val known = day.food.isEmpty() || totals.kcalWithData > 0
    fun amt(k: String) = if (!known) "–" else formatAmount(totals[k], NUTRIENT_BY_KEY.getValue(k).unit).replace(" g", "g").replace(" mg", "mg").replace(" µg", "µg")
    fun pc(k: String) = if (!known) "" else percentOf(totals[k], tg[k])?.let { "$it%" } ?: ""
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
        LabelRow(boldThen("Total Fat", " ${amt("fat")}"), pc("fat"), rightBold = true)
        LabelRow(boldThen("", "Saturated Fat ${amt("sat")}"), pc("sat"), rightBold = true, indent = true)
        LabelRow(boldThen("Sodium", " ${amt("na")}"), pc("na"), rightBold = true)
        LabelRow(boldThen("Total Carbohydrate", " ${amt("carb")}"), pc("carb"), rightBold = true)
        LabelRow(boldThen("", "Dietary Fiber ${amt("fib")}"), pc("fib"), rightBold = true, indent = true)
        LabelRow(boldThen("", "Total Sugars ${amt("sug")}"), "", indent = true)
        LabelRow(boldThen("Protein", " ${fmt(day.protein)}g of ${pl.proteinG}g"), pct(day.protein, pl.proteinG), rightBold = true)
        Rule(10.dp)
        LabelRow(boldThen("", "Vitamin D ${amt("vD")}"), pc("vD"), topRule = false)
        LabelRow(boldThen("", "Calcium ${amt("ca")}"), pc("ca"))
        LabelRow(boldThen("", "Iron ${amt("fe")}"), pc("fe"))
        LabelRow(boldThen("", "Potassium ${amt("k")}"), pc("k"))
        Rule(5.dp)
        LabelRow(boldThen("Water", "  ${fmt(day.waterTotal)} of ${p.water} oz"), pct(day.waterTotal, p.water), rightBold = true, topRule = false)
        LabelRow(boldThen("Steps", "  ${fmt(day.steps)} of ${fmt(p.steps)}"), pct(day.steps, p.steps), rightBold = true)
        Rule(5.dp)
        val coverage = if (day.food.isNotEmpty() && totals.coverage < 0.99) {
            "Fat, carbs, vitamins and minerals count only foods you looked up or scanned (${(totals.coverage * 100).roundToInt()}% of today's calories). "
        } else ""
        Fine(
            coverage + if (pl.held) {
                "Budget held at ${fmt(pl.floor)}, the usual floor without medical supervision. Workouts you log add their extra burn. All vitamins and minerals are on the Health tab."
            } else {
                "Budget is ${fmt(pl.maintenance)} desk-job maintenance minus ${fmt(pl.deficit)} for about " +
                    "${paceText(pl.paceLb)} a week, at a ${f1(weight)} lb trend weight. Workouts you log add their extra burn. " +
                    "All vitamins and minerals are on the Health tab."
            },
            Modifier.padding(top = 8.dp, bottom = 4.dp),
        )
    }
}

@Composable
private fun CalorieBar(day: Day, avail: Int) {
    val c = LocalInk.current
    val shades = c.meals
    val perMeal = MEALS.map { m -> day.food.filter { it.meal == m }.sumOf { it.kcal } }
    val total = max(avail, day.eaten).coerceAtLeast(1)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 8.dp).height(18.dp).background(c.soft)) {
        val full = maxWidth
        Row(Modifier.fillMaxSize()) {
            var first = true
            perMeal.forEachIndexed { i, k ->
                if (k > 0) {
                    // A 2 dp gap in the page color between meals, so neighbors never blur together.
                    val w = full * (k.toFloat() / total)
                    if (!first) Box(Modifier.fillMaxHeight().width(2.dp).background(c.bg))
                    Box(Modifier.fillMaxHeight().width((w - if (first) 0.dp else 2.dp).coerceAtLeast(1.dp)).background(shades[i]))
                    first = false
                }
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

/* ---------- logging food ---------- */

@Composable
private fun FoodPanel(date: String, day: Day, data: AppData) {
    val c = LocalInk.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val aiState by LocalAi.state.collectAsState()
    val aiEngine by LocalAi.engine.collectAsState()
    var text by rememberSaveable { mutableStateOf("") }
    var meal by rememberSaveable { mutableStateOf(LocalTime.now().let { autoMeal(it.hour, it.minute) }) }
    val log by FoodLog.ui.collectAsState()
    val requested = Nav.mealRequest
    LaunchedEffect(requested) {
        if (requested != null && requested in MEALS) {
            meal = requested
            Nav.mealRequest = null
        }
    }
    var manual by rememberSaveable { mutableStateOf(false) }
    var typedCode by rememberSaveable { mutableStateOf("") }
    val recents = remember(data.days) { recentFoods(data.days) }
    val busy = log.busy

    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current

    fun lookUp() {
        keyboard?.hide()
        if (text.isBlank()) {
            FoodLog.error("Type what you ate first, like \"2 eggs and toast\".")
            return
        }
        FoodLog.lookUp(context, text)
    }

    fun handleCode(raw: String) = FoodLog.barcode(raw)

    fun scan() {
        val options = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E, Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8)
            .enableAutoZoom()
            .build()
        runCatching {
            GmsBarcodeScanning.getClient(context, options).startScan()
                .addOnSuccessListener { b -> b.rawValue?.let { handleCode(it) } }
                .addOnFailureListener { e -> FoodLog.error("The scanner couldn't start (${e.message}). Type the barcode digits below instead.") }
        }.onFailure { FoodLog.error("The scanner isn't available on this phone. Type the barcode digits below instead.") }
    }

    Panel("Log food") {
        Field(
            text, { text = it.take(200) }, "What did you eat?", Modifier.fillMaxWidth(),
            placeholder = "2 eggs, toast with butter, coffee", imeAction = ImeAction.Search, onDone = { lookUp() },
        )
        Choices(MEALS, MEALS.indexOf(meal), { meal = MEALS[it] }, Modifier.padding(top = 10.dp))
        SpacedRow(Modifier.padding(top = 10.dp)) {
            InkButton("Look up", onClick = { lookUp() }, enabled = busy == null)
            InkButton("Scan barcode", onClick = { scan() }, ghost = true, enabled = busy == null)
        }
        if (log.menu == null && log.dish == null) {
            Text(
                "Ate out? Look up a restaurant dish",
                color = c.ink,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                modifier = Modifier.padding(top = 4.dp).heightIn(min = 44.dp).clickable(role = Role.Button) { FoodLog.openRestaurant() }.padding(vertical = 12.dp),
            )
        }
        val engineNote = when (aiState) {
            is AiState.Ready -> "${aiEngine.label} reads what you type on the phone; numbers come from the USDA food database."
            is AiState.Off -> "Matching words against the USDA food database. Turn on on-device AI in Settings for better matching."
            else -> "On-device AI isn't ready, so this matches words against the USDA food database. See Settings."
        }
        if (busy != null) {
            Text(busy, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.padding(top = 10.dp))
            androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp), color = c.cal, trackColor = c.soft)
        } else {
            Fine(engineNote, Modifier.padding(top = 8.dp))
        }
        log.error?.let { Text(it, color = c.cal, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 8.dp)) }

        log.menu?.let { m -> if (log.dish == null) RestaurantCard(m, busy != null) }
        log.dish?.let { e ->
            DishCard(e, meal, busy != null, hasMenu = log.menu?.page != null, onAdd = { f ->
                Repository.addFood(date, listOf(f))
                Toasts.show("Added ${f.name} to $meal")
                FoodLog.clear()
                text = ""
            })
        }
        log.result?.let { r ->
            LookupCard(r, meal, onChange = { FoodLog.setResult(it) }, onAdd = { foods ->
                Repository.addFood(date, foods)
                Toasts.show("Added ${foods.size} to $meal")
                FoodLog.clear()
                text = ""
            }, onDiscard = { FoodLog.clear() })
        }
        log.scanned?.let { prod ->
            ProductCard(prod, meal, onAdd = { f ->
                Repository.addFood(date, listOf(f))
                Toasts.show("Added ${f.name} to $meal")
                FoodLog.clear()
            }, onDiscard = { FoodLog.clear() })
        }
        log.unknownCode?.let { code ->
            LabelEntry(code, onSaved = { prod ->
                scope.launch { Barcodes.remember(prod) }
                FoodLog.setScanned(prod)
            }, onCancel = { FoodLog.clearUnknown() })
        }

        SpacedRow(Modifier.padding(top = 10.dp)) {
            Field(typedCode, { v -> typedCode = v.filter { it.isDigit() }.take(14) }, "Or type a barcode", Modifier.weight(1f), number = true, onDone = {
                if (typedCode.length >= 8) handleCode(typedCode)
            })
            InkButton("Find", ghost = true, enabled = typedCode.length >= 8 && busy == null, onClick = { handleCode(typedCode) })
        }

        Text(
            if (manual) "Hide calorie entry" else "Know the calories? Enter them yourself",
            color = c.ink,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            modifier = Modifier.padding(top = 12.dp).heightIn(min = 44.dp).clickable(role = Role.Button) { manual = !manual }.padding(vertical = 12.dp),
        )
        if (manual) ManualEntry(date, meal, text) { text = "" }

        if (recents.isNotEmpty()) {
            LazyRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                append(f.name.take(36))
                                withStyle(SpanStyle(color = c.mute)) { append("  ${fmt(f.kcal)}") }
                            },
                            maxLines = 1,
                            fontSize = 15.sp,
                        )
                    }
                }
            }
        }

        PlannedMeals(date, data)
        if (day.food.isEmpty()) {
            Text("Nothing logged for this day yet.", color = c.mute, modifier = Modifier.padding(top = 14.dp))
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
                            val sub = listOfNotNull(
                                f.portion, if (f.est) "estimate" else null, if (f.nutrients.isEmpty()) "calories only" else null,
                                io.github.bags156.dailyfacts.data.Hydration.of(f).takeIf { it > 0 }?.let { "${fmt(it)} oz toward water" },
                            )
                            if (sub.isNotEmpty()) withStyle(SpanStyle(color = c.mute, fontSize = 13.sp)) { append("\n" + sub.joinToString(" · ")) }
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

@Composable
private fun LookupCard(r: LookupResult, meal: String, onChange: (LookupResult) -> Unit, onAdd: (List<Food>) -> Unit, onDiscard: () -> Unit) {
    val c = LocalInk.current
    val foods = r.items.map { it.food.toFood(it.resolved.grams, it.resolved.label, meal) }
    Column(Modifier.fillMaxWidth().padding(top = 12.dp).border(1.5.dp, c.ink).background(c.soft).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Found", fontWeight = FontWeight.Black, fontSize = 18.sp, modifier = Modifier.weight(1f))
            Text("${fmt(foods.sumOf { it.kcal })} cal · ${fmt(foods.sumOf { it.protein })} g protein", fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        LookupRows(r, meal, onChange, onEmpty = onDiscard)
        Fine(
            (if (r.usedAi) "Read on the phone by on-device AI. " else "") + "Nutrients from USDA FoodData Central. Use − + or Change if the amount or food is off.",
            Modifier.padding(top = 10.dp),
        )
        r.aiNote?.let { Fine(it, Modifier.padding(top = 6.dp), color = c.cal) }
        SpacedRow(Modifier.padding(top = 10.dp)) {
            InkButton("Add to $meal", onClick = { onAdd(foods) })
            InkButton("Discard", ghost = true, onClick = onDiscard)
        }
    }
}

/** The foods of a lookup, each with − + for the amount, Change for another database match, and × to drop it. */
@Composable
internal fun LookupRows(r: LookupResult, meal: String, onChange: (LookupResult) -> Unit, onEmpty: () -> Unit, from: (LookupItem) -> String = { "you typed \"${it.parsed.text}\"" }) {
    val c = LocalInk.current
    val foods = r.items.map { it.food.toFood(it.resolved.grams, it.resolved.label, meal) }
    r.items.forEachIndexed { i, item ->
        val f = foods[i]
        var open by remember(item) { mutableStateOf(false) }
        Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
            Rule(1.dp, c.edge)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(item.food.description, fontSize = 15.sp, fontWeight = FontWeight.Bold, lineHeight = 19.sp)
                    Text(
                        "${item.resolved.label} · ${item.resolved.grams.roundToInt()} g · ${from(item)}" +
                            if (f.waterOz > 0) " · ${fmt(f.waterOz)} oz toward water" else "",
                        fontSize = 13.sp, color = c.mute, lineHeight = 17.sp,
                    )
                }
                Text("${fmt(f.kcal)}", fontWeight = FontWeight.Black, modifier = Modifier.padding(start = 8.dp))
            }
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StepButton("−", "Less") {
                    val a = item.amount
                    val next = (a - if (a <= 1.0) 0.25 else 0.5).coerceAtLeast(0.25)
                    onChange(r.copy(items = r.items.toMutableList().also { it[i] = item.withAmount(next) }))
                }
                Text(io.github.bags156.dailyfacts.food.FoodParser.num(item.amount), fontWeight = FontWeight.Bold, modifier = Modifier.width(36.dp), textAlign = TextAlign.Center)
                StepButton("+", "More") {
                    val a = item.amount
                    onChange(r.copy(items = r.items.toMutableList().also { it[i] = item.withAmount(a + if (a < 1.0) 0.25 else 0.5) }))
                }
                Box {
                    InkButton("Change", ghost = true, enabled = item.candidates.size > 1, onClick = { open = true })
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        item.candidates.forEachIndexed { j, cand ->
                            DropdownMenuItem(
                                text = { Text(cand.description, fontWeight = if (j == item.choice) FontWeight.Bold else FontWeight.Normal) },
                                onClick = {
                                    open = false
                                    onChange(r.copy(items = r.items.toMutableList().also { it[i] = item.copy(choice = j) }))
                                },
                            )
                        }
                    }
                }
                Box(
                    Modifier.size(44.dp).clickable(onClickLabel = "Drop ${item.parsed.text}", role = Role.Button) {
                        val rest = r.items.filterIndexed { j, _ -> j != i }
                        if (rest.isEmpty()) onEmpty() else onChange(r.copy(items = rest))
                    },
                    contentAlignment = Alignment.Center,
                ) { Text("×", fontSize = 22.sp, color = c.mute) }
            }
        }
    }
}

@Composable
private fun ProductCard(p: Product, meal: String, onAdd: (Food) -> Unit, onDiscard: () -> Unit) {
    val c = LocalInk.current
    val serving = p.servingGrams
    var servings by remember(p) { mutableStateOf(1.0) }
    val grams = (serving ?: 100.0) * servings
    val label = if (serving != null) "${io.github.bags156.dailyfacts.food.FoodParser.num(servings)} serving${if (servings == 1.0) "" else "s"}" + (p.servingLabel?.let { " ($it)" } ?: "")
    else "${grams.roundToInt()} g"
    val f = p.toFood(grams, label, meal)
    Column(Modifier.fillMaxWidth().padding(top = 12.dp).border(1.5.dp, c.ink).background(c.soft).padding(12.dp)) {
        Text(p.title, fontWeight = FontWeight.Black, fontSize = 18.sp, lineHeight = 22.sp)
        Text("Barcode ${p.barcode} · ${p.source}", fontSize = 13.sp, color = c.mute)
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StepButton("−", "Less") { servings = (servings - if (servings <= 1.0) 0.25 else 0.5).coerceAtLeast(0.25) }
            Text(io.github.bags156.dailyfacts.food.FoodParser.num(servings), fontWeight = FontWeight.Bold, modifier = Modifier.width(36.dp), textAlign = TextAlign.Center)
            StepButton("+", "More") { servings += if (servings < 1.0) 0.25 else 0.5 }
            Text(if (serving != null) "× ${serving.roundToInt()} g serving" else "× 100 g", color = c.mute, fontSize = 14.sp)
        }
        Text(
            "${fmt(f.kcal)} cal · ${fmt(f.protein)} g protein · ${fmt(f.nutrients["carb"] ?: 0.0)} g carbs · ${fmt(f.nutrients["fat"] ?: 0.0)} g fat" +
                (f.nutrients["na"]?.let { " · ${fmt(it)} mg sodium" } ?: ""),
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            modifier = Modifier.padding(top = 10.dp),
        )
        if (f.waterOz > 0) Fine("Counts ${fmt(f.waterOz)} oz toward your water goal.", Modifier.padding(top = 4.dp))
        SpacedRow(Modifier.padding(top = 10.dp)) {
            InkButton("Add to $meal", onClick = { onAdd(f) })
            InkButton("Discard", ghost = true, onClick = onDiscard)
        }
    }
}

/** Nutrition Facts typed in once from the package; saved so the barcode scans next time. */
@Composable
private fun LabelEntry(barcode: String, onSaved: (Product) -> Unit, onCancel: () -> Unit) {
    val c = LocalInk.current
    var name by remember { mutableStateOf("") }
    var serving by remember { mutableStateOf("") }
    val fields = listOf("kcal" to "Calories", "pro" to "Protein, g", "carb" to "Carbs, g", "fat" to "Fat, g", "fib" to "Fiber, g", "sug" to "Sugars, g", "na" to "Sodium, mg")
    var values by remember { mutableStateOf(fields.associate { it.first to "" }) }
    val g = serving.toDoubleOrNull()
    val ok = name.isNotBlank() && g != null && g > 0 && values["kcal"]?.toDoubleOrNull() != null
    Column(Modifier.fillMaxWidth().padding(top = 12.dp).border(1.5.dp, c.ink).padding(12.dp)) {
        Text("From the label", fontWeight = FontWeight.Black, fontSize = 18.sp)
        Fine("Per serving, as printed on the Nutrition Facts panel.", Modifier.padding(bottom = 6.dp))
        Field(name, { name = it.take(80) }, "Product name", Modifier.fillMaxWidth(), imeAction = ImeAction.Next)
        Field(serving, { v -> serving = v.filter { it.isDigit() || it == '.' }.take(6) }, "Serving size, g", Modifier.fillMaxWidth().padding(top = 6.dp), decimal = true, imeAction = ImeAction.Next)
        fields.chunked(2).forEach { pair ->
            SpacedRow(Modifier.padding(top = 6.dp)) {
                pair.forEach { (k, label) ->
                    Field(values.getValue(k), { v -> values = values + (k to v.filter { it.isDigit() || it == '.' }.take(6)) }, label, Modifier.weight(1f), decimal = true, imeAction = ImeAction.Next)
                }
                if (pair.size == 1) Box(Modifier.weight(1f))
            }
        }
        SpacedRow(Modifier.padding(top = 10.dp)) {
            InkButton("Save product", enabled = ok, onClick = {
                val per = fields.mapNotNull { (k, _) -> values[k]?.toDoubleOrNull()?.let { k to it * 100.0 / g!! } }.toMap()
                onSaved(Product(barcode, name.trim(), "", per, g, "${g!!.roundToInt()} g", "Your label"))
            })
            InkButton("Cancel", ghost = true, onClick = onCancel)
        }
    }
}

@Composable
private fun ManualEntry(date: String, meal: String, prefill: String, onAdded: () -> Unit) {
    val c = LocalInk.current
    var name by remember(prefill) { mutableStateOf(prefill) }
    var kcal by remember { mutableStateOf("") }
    var prot by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth()) {
        Field(name, { name = it.take(120) }, "Food", Modifier.fillMaxWidth(), imeAction = ImeAction.Next)
        SpacedRow(Modifier.padding(top = 6.dp)) {
            Field(kcal, { v -> kcal = v.filter { it.isDigit() }.take(4) }, "Calories", Modifier.weight(1f), number = true, imeAction = ImeAction.Next)
            Field(prot, { v -> prot = v.filter { it.isDigit() }.take(3) }, "Protein, g", Modifier.weight(1f), number = true)
            InkButton("Add", enabled = name.isNotBlank() && kcal.toIntOrNull() != null, onClick = {
                Repository.addFood(date, listOf(Food(newId(), name.trim(), kcal.toInt().coerceIn(0, 5000), prot.toIntOrNull()?.coerceIn(0, 300) ?: 0, meal)))
                Toasts.show("Added ${name.trim()} to $meal")
                name = ""
                kcal = ""
                prot = ""
                onAdded()
            })
        }
        Fine("Foods entered this way count toward calories and protein only.", Modifier.padding(top = 6.dp), color = c.mute)
    }
}

/* ---------- water ---------- */

@Composable
private fun WaterPanel(date: String, day: Day, p: Profile) {
    val c = LocalInk.current
    val cup = p.cup.coerceAtLeast(1)
    val goalCups = max(1, ceil(p.water / cup.toDouble()).toInt())
    val full = day.waterTotal / cup
    val shown = max(goalCups, full)
    // Tapping cups sets the total; waters logged as food already fill some of them.
    fun setTotal(oz: Int) = Repository.setWater(date, max(0, oz - day.drinkWater))
    Panel("Water") {
        (0 until shown).chunked(8).forEach { row ->
            Row(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { i ->
                    Cup(filled = i < full, extra = i >= goalCups, label = if (i < full) "Empty cup ${i + 1}" else "Fill cup ${i + 1}") {
                        setTotal(if (i == full - 1) i * cup else (i + 1) * cup)
                    }
                }
            }
        }
        SpacedRow(Modifier.padding(top = 4.dp)) {
            InkButton("− Cup", onClick = { Repository.setWater(date, max(0, day.water - cup)) }, ghost = true)
            InkButton("+ Cup", onClick = { Repository.setWater(date, day.water + cup) })
            Text("${fmt(day.waterTotal)} of ${p.water} oz", color = c.mute)
        }
        if (day.drinkWater > 0) {
            Fine("Includes ${fmt(day.drinkWater)} oz from waters you logged as food.", Modifier.padding(top = 6.dp))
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

