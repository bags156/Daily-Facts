package io.github.bags156.dailyfacts.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bags156.dailyfacts.ai.AiState
import io.github.bags156.dailyfacts.ai.AiTasks
import io.github.bags156.dailyfacts.ai.AppScope
import io.github.bags156.dailyfacts.ai.LocalAi
import io.github.bags156.dailyfacts.data.AppData
import io.github.bags156.dailyfacts.data.Finding
import io.github.bags156.dailyfacts.data.Level
import io.github.bags156.dailyfacts.data.NUTRIENTS
import io.github.bags156.dailyfacts.data.NutrientGroup
import io.github.bags156.dailyfacts.data.NutrientTotals
import io.github.bags156.dailyfacts.data.Profile
import io.github.bags156.dailyfacts.data.TargetKind
import io.github.bags156.dailyfacts.data.averageTotals
import io.github.bags156.dailyfacts.data.formatAmount
import io.github.bags156.dailyfacts.data.insights
import io.github.bags156.dailyfacts.data.nutrientTotals
import io.github.bags156.dailyfacts.data.plan
import io.github.bags156.dailyfacts.data.targets
import io.github.bags156.dailyfacts.data.trend
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.roundToInt

/** Cached so leaving and returning to the tab doesn't re-run the model. */
private object CoachCache {
    var note: String = ""
    var forDay: String = ""
}

@Composable
fun HealthScreen(data: AppData) {
    val c = LocalInk.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val aiState by LocalAi.state.collectAsState()
    val engine by LocalAi.engine.collectAsState()
    val today = LocalDate.now()
    val findings = remember(data) { insights(data, today) }
    var note by remember { mutableStateOf(if (CoachCache.forDay == today.toString()) CoachCache.note else "") }
    var busy by remember { mutableStateOf(false) }
    var question by rememberSaveable { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    var asking by remember { mutableStateOf(false) }
    var view by rememberSaveable { mutableIntStateOf(1) }
    val ready = aiState is AiState.Ready

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 120.dp)) {
        item {
            ScreenTitle("Health")
            Text(
                "Suggestions from your last week of meals, water, steps, sleep and weight, against your plan and standard daily targets.",
                color = c.mute, fontSize = 16.sp, lineHeight = 22.sp, modifier = Modifier.padding(top = 6.dp),
            )
        }
        item {
            Panel("Coach") {
                if (ready) {
                    if (note.isNotBlank()) Text(note, fontSize = 17.sp, lineHeight = 25.sp)
                    InkButton(
                        if (busy) "Thinking…" else if (note.isBlank()) "Get suggestions" else "Refresh",
                        ghost = note.isNotBlank(),
                        enabled = !busy && findings.isNotEmpty(),
                        modifier = Modifier.padding(top = 10.dp),
                        onClick = {
                            busy = true
                            scope.launch {
                                val r = AppScope.within(120_000) { AiTasks.coach(context, data, findings) }
                                note = when {
                                    r == null -> "The on-device model didn't answer within two minutes. Check Settings → On-device AI."
                                    r.isFailure -> "The on-device model couldn't answer (${r.exceptionOrNull()?.message})."
                                    else -> r.getOrNull().orEmpty()
                                }
                                CoachCache.note = note
                                CoachCache.forDay = today.toString()
                                busy = false
                            }
                        },
                    )
                    Fine("Written on this phone by ${engine.label} from the findings below. Nothing is sent anywhere.", Modifier.padding(top = 8.dp))
                    Text("Ask about your nutrition", fontWeight = FontWeight.Black, fontSize = 15.sp, modifier = Modifier.padding(top = 18.dp))
                    SpacedRow(Modifier.padding(top = 6.dp)) {
                        Field(question, { question = it.take(240) }, "Can I fit pizza in tonight?", Modifier.weight(1f), imeAction = ImeAction.Send, onDone = {})
                        InkButton(if (asking) "…" else "Ask", enabled = question.isNotBlank() && !asking, onClick = {
                            asking = true
                            val q = question
                            scope.launch {
                                val r = AppScope.within(120_000) { AiTasks.ask(context, data, q) }
                                answer = when {
                                    r == null -> "The on-device model didn't answer within two minutes. Check Settings → On-device AI."
                                    r.isFailure -> "The on-device model couldn't answer (${r.exceptionOrNull()?.message})."
                                    else -> r.getOrNull().orEmpty()
                                }
                                asking = false
                            }
                        })
                    }
                    if (answer.isNotBlank()) Text(answer, fontSize = 16.sp, lineHeight = 23.sp, modifier = Modifier.padding(top = 10.dp))
                } else {
                    Text(
                        when (val s = aiState) {
                            is AiState.Off -> "On-device AI is off. The findings below still update from your log; turn on Gemini Nano or Gemma 4 under Settings for written suggestions and questions."
                            is AiState.Working -> s.message
                            is AiState.NeedsSetup -> "${engine.label} needs setting up under Settings. " + s.message
                            is AiState.Unavailable -> s.message
                            else -> "Checking on-device AI…"
                        },
                        fontSize = 15.sp, lineHeight = 21.sp,
                    )
                    InkButton("Open Settings", ghost = true, modifier = Modifier.padding(top = 10.dp), onClick = { Nav.tab = Tab.Settings })
                }
            }
        }
        item {
            Panel("This week") {
                findings.forEach { FindingRow(it) }
            }
        }
        item {
            val p = data.profile ?: Profile()
            val pl = plan(p, trend(data.weights).lastOrNull()?.avg ?: p.wt)
            val tg = targets(p, pl)
            val todayTotals = nutrientTotals(data.day(today.toString()).food)
            val week = averageTotals((0..6).map { data.day(today.minusDays(it.toLong()).toString()) })
            val shown: NutrientTotals? = if (view == 0) todayTotals.takeIf { data.day(today.toString()).food.isNotEmpty() } else week
            Panel("Nutrients") {
                Choices(listOf("Today", "7-day average"), view, { view = it })
                if (shown == null) {
                    Text("Nothing logged yet.", color = c.mute, modifier = Modifier.padding(top = 12.dp))
                } else if (shown.coverage < 0.25) {
                    Text(
                        "Protein ${shown["pro"].roundToInt()} g. The rest needs foods you looked up or scanned: only ${(shown.coverage * 100).roundToInt()}% of these calories have full nutrient data.",
                        fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.padding(top = 12.dp),
                    )
                } else {
                    if (shown.coverage < 0.99) {
                        Fine("Beyond calories and protein, these count only foods you looked up or scanned (${(shown.coverage * 100).roundToInt()}% of calories).", Modifier.padding(top = 10.dp))
                    }
                    val kcal = shown["kcal"]
                    if (kcal > 0) {
                        val pPct = shown["pro"] * 4 / kcal * 100
                        val cPct = shown["carb"] * 4 / kcal * 100
                        val fPct = shown["fat"] * 9 / kcal * 100
                        Text(
                            "Calories from protein ${pPct.roundToInt()}% · carbs ${cPct.roundToInt()}% · fat ${fPct.roundToInt()}%",
                            fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp),
                        )
                        MacroSplit(pPct, cPct, fPct)
                        Fine("Typical healthy ranges: protein 10–35%, carbs 45–65%, fat 20–35%. Higher protein suits weight loss.", Modifier.padding(top = 4.dp))
                    }
                    listOf(NutrientGroup.Macro to "Macros", NutrientGroup.Vitamin to "Vitamins", NutrientGroup.Mineral to "Minerals").forEach { (g, title) ->
                        Text(title, fontWeight = FontWeight.Black, fontSize = 16.sp, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
                        NUTRIENTS.filter { it.group == g && it.key != "kcal" }.forEach { n ->
                            NutrientRow(n.name, shown[n.key], n.unit, tg[n.key]?.amount, tg[n.key]?.kind)
                        }
                    }
                    Fine("Targets: National Academies RDAs and adequate intakes for your age and sex; sodium and saturated fat are limits.", Modifier.padding(top = 10.dp))
                }
            }
        }
    }
}

@Composable
private fun FindingRow(f: Finding) {
    val c = LocalInk.current
    val mark = when (f.level) {
        Level.Act -> c.cal
        Level.Watch -> c.ink
        Level.Good -> c.edge
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Box(Modifier.padding(top = 4.dp, end = 10.dp).width(6.dp).height(18.dp).background(mark))
            Column(Modifier.weight(1f)) {
                Text(f.title, fontWeight = FontWeight.Black, fontSize = 16.sp, lineHeight = 20.sp)
                Text(f.detail, fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.padding(top = 2.dp))
                if (f.ideas.isNotEmpty()) {
                    Text("Try: " + f.ideas.joinToString(", "), fontSize = 14.sp, lineHeight = 20.sp, color = c.mute, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun MacroSplit(p: Double, cPct: Double, f: Double) {
    val c = LocalInk.current
    val total = (p + cPct + f).coerceAtLeast(1.0)
    Row(Modifier.fillMaxWidth().padding(top = 6.dp).height(14.dp)) {
        if (p > 0) Box(Modifier.weight((p / total).toFloat()).fillMaxHeight().background(c.ink))
        if (cPct > 0) Box(Modifier.weight((cPct / total).toFloat()).fillMaxHeight().background(c.cal))
        if (f > 0) Box(Modifier.weight((f / total).toFloat()).fillMaxHeight().background(c.h2o))
    }
}

@Composable
private fun NutrientRow(name: String, amount: Double, unit: String, target: Double?, kind: TargetKind?) {
    val c = LocalInk.current
    val pct = if (target != null && target > 0) amount / target else null
    val color = when {
        pct == null -> c.mute
        kind == TargetKind.AtMost && pct > 1.0 -> c.cal
        kind == TargetKind.AtLeast && pct < 0.7 -> c.cal
        else -> c.ink
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, fontSize = 15.sp, modifier = Modifier.weight(1f))
            Text(
                formatAmount(amount, unit) + (target?.let { " / " + formatAmount(it, unit) } ?: ""),
                fontSize = 14.sp, color = c.mute, modifier = Modifier.padding(end = 10.dp),
            )
            Text(pct?.let { "${(it * 100).roundToInt()}%" } ?: "", fontWeight = FontWeight.Black, fontSize = 15.sp, modifier = Modifier.width(48.dp), textAlign = TextAlign.End)
        }
        if (pct != null) {
            Box(Modifier.fillMaxWidth().padding(top = 3.dp).height(6.dp).background(c.soft)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(pct.toFloat().coerceIn(0f, 1f)).background(color))
            }
        }
    }
}
