package io.github.bags156.dailyfacts.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bags156.dailyfacts.ai.AiEngine
import io.github.bags156.dailyfacts.ai.AiState
import io.github.bags156.dailyfacts.ai.GemmaEngine
import io.github.bags156.dailyfacts.ai.LocalAi
import io.github.bags156.dailyfacts.health.SleepSource
import io.github.bags156.dailyfacts.health.StepsSource
import androidx.health.connect.client.PermissionController
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import io.github.bags156.dailyfacts.data.AppData
import io.github.bags156.dailyfacts.data.Plan
import io.github.bags156.dailyfacts.data.Profile
import io.github.bags156.dailyfacts.data.Repository
import io.github.bags156.dailyfacts.data.checkPlan
import io.github.bags156.dailyfacts.data.plan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToLong

private val PACES = listOf(0.5, 1.0, 1.5)

@Composable
fun PlanScreen(data: AppData) {
    val c = LocalInk.current
    val saved = data.profile
    val base = saved ?: Profile()
    val lastWeight = data.weights.maxByOrNull { it.date }?.lb

    var sex by rememberSaveable(saved) { mutableStateOf(base.sex) }
    var age by rememberSaveable(saved) { mutableStateOf(base.age.toString()) }
    var ft by rememberSaveable(saved) { mutableStateOf(base.ft.toString()) }
    var inch by rememberSaveable(saved) { mutableStateOf(base.inch.toString()) }
    var wt by rememberSaveable(saved, lastWeight) { mutableStateOf(f1(lastWeight ?: base.wt)) }
    var goal by rememberSaveable(saved) { mutableStateOf(trim(base.goal)) }
    var pace by rememberSaveable(saved) { mutableStateOf(PACES.indexOfFirst { abs(it - base.pace) < 0.01 }.let { if (it < 0) 1 else it }) }
    var steps by rememberSaveable(saved) { mutableStateOf(base.steps.toString()) }
    var water by rememberSaveable(saved) { mutableStateOf(base.water.toString()) }
    var cup by rememberSaveable(saved) { mutableStateOf(base.cup.toString()) }
    var message by remember { mutableStateOf<String?>(null) }

    val draft = Profile(
        sex = sex,
        age = age.toIntOrNull() ?: 0,
        ft = ft.toIntOrNull() ?: 0,
        inch = inch.toIntOrNull() ?: -1,
        wt = wt.toDoubleOrNull() ?: 0.0,
        goal = goal.toDoubleOrNull() ?: 0.0,
        pace = PACES[pace],
        steps = steps.toIntOrNull() ?: -1,
        water = water.toIntOrNull() ?: 0,
        cup = cup.toIntOrNull() ?: 0,
        created = saved?.created?.ifBlank { null } ?: LocalDate.now().toString(),
    )
    val problem = checkPlan(draft)
    val result = if (problem == null) plan(draft, draft.wt) else null

    fun digits(max: Int) = { v: String -> v.filter { it.isDigit() }.take(max) }
    fun decimal(v: String) = v.filter { it.isDigit() || it == '.' }.take(5)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 120.dp)) {
        item {
            ScreenTitle("Your plan")
            Text(
                if (saved == null) {
                    "Start here. These numbers are placeholders: put in your own and the label works out your daily budget as you type."
                } else {
                    "Change any number and the budget updates as you type. Nothing changes until you save."
                },
                color = c.mute,
                fontSize = 16.sp,
                lineHeight = 22.sp,
                modifier = Modifier.padding(top = 6.dp, bottom = 16.dp),
            )
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Choices(listOf("Male", "Female"), if (sex == "f") 1 else 0, { sex = if (it == 1) "f" else "m" })
                SpacedRow {
                    Field(age, { age = digits(3)(it) }, "Age", Modifier.weight(1f), number = true, imeAction = ImeAction.Next)
                    Field(ft, { ft = digits(1)(it) }, "Height, ft", Modifier.weight(1f), number = true, imeAction = ImeAction.Next)
                    Field(inch, { inch = digits(2)(it) }, "in", Modifier.weight(1f), number = true, imeAction = ImeAction.Next)
                }
                SpacedRow {
                    Field(wt, { wt = decimal(it) }, "Current weight, lb", Modifier.weight(1f), decimal = true, imeAction = ImeAction.Next)
                    Field(goal, { goal = decimal(it) }, "Goal weight, lb", Modifier.weight(1f), decimal = true, imeAction = ImeAction.Next)
                }
                Text("Pace", fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
                Choices(listOf("½ lb a week", "1 lb a week", "1½ lb a week"), pace, { pace = it })
                SpacedRow {
                    Field(steps, { steps = digits(5)(it) }, "Step goal", Modifier.weight(1f), number = true, imeAction = ImeAction.Next)
                    Field(water, { water = digits(3)(it) }, "Water, oz", Modifier.weight(1f), number = true, imeAction = ImeAction.Next)
                    Field(cup, { cup = digits(2)(it) }, "Cup, oz", Modifier.weight(1f), number = true)
                }
            }
        }
        item { PlanFacts(result, draft, problem) }
        item {
            InkButton("Save plan", enabled = problem == null, modifier = Modifier.padding(top = 16.dp), onClick = {
                val weighIn = lastWeight == null || abs(lastWeight - draft.wt) > 0.05
                val first = saved == null
                Repository.saveProfile(draft, weighInToday = weighIn)
                message = "Plan saved. Your daily budget is ${fmt(result?.budget ?: 0)} calories."
                if (first) {
                    Nav.tab = Tab.Today
                    Toasts.show("Plan saved. Here's your day.")
                }
            })
            message?.let { Text(it, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
        }
        if (saved != null) {
            item { AiSettings() }
            item { HealthConnectSettings() }
            item { DataSettings() }
        }
    }
}

private fun trim(d: Double): String = if (d == Math.floor(d)) d.toLong().toString() else f1(d)

@Composable
private fun PlanFacts(pl: Plan?, p: Profile, problem: String?) {
    val c = LocalInk.current
    Column(Modifier.fillMaxWidth().padding(top = 20.dp).border(1.5.dp, c.ink).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Text("Plan Facts", fontSize = 40.sp, fontWeight = FontWeight.Black, lineHeight = 42.sp, letterSpacing = (-0.5).sp)
        Rule(10.dp)
        Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
            Text("Daily calorie budget", Modifier.weight(1f).padding(bottom = 10.dp), fontSize = 20.sp, fontWeight = FontWeight.Black, lineHeight = 22.sp)
            Text(pl?.let { fmt(it.budget) } ?: "—", fontSize = 64.sp, fontWeight = FontWeight.Black, lineHeight = 64.sp, letterSpacing = (-2).sp, maxLines = 1)
        }
        Rule(5.dp)
        if (pl == null) {
            Text(problem.orEmpty(), color = c.cal, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 10.dp))
            return@Column
        }
        val goalDate = if (pl.weeksToGoal.isFinite()) monthYear(LocalDate.now().plusDays((pl.weeksToGoal * 7).roundToLong())) else "—"
        LabelRow(boldThen("", "Resting burn"), "${fmt(pl.bmr)} cal", topRule = false)
        LabelRow(boldThen("", "Desk-job maintenance"), "${fmt(pl.maintenance)} cal")
        LabelRow(boldThen("", "Daily deficit"), "− ${fmt(pl.deficit)} cal")
        LabelRow(boldThen("Protein target", ""), "${pl.proteinG} g", rightBold = true)
        LabelRow(boldThen("", "Expected pace"), "${f1(pl.paceLb)} lb a week")
        LabelRow(boldThen("Goal reached around", ""), goalDate, rightBold = true)
        Rule(5.dp)
        Fine(
            (if (pl.held) "Your budget is held at ${fmt(pl.floor)}, the usual floor without medical supervision, so the pace is slower than you picked. " else "") +
                "Resting burn uses the Mifflin-St Jeor formula; maintenance assumes a desk-job day (×1.2). Logged workouts add to the " +
                "budget; everyday steps don't, since the baseline already counts them. Protein is 0.8 g per pound of your " +
                "${trim(p.goal)} lb goal. The date assumes a steady pace; real loss slows as weight drops.",
            Modifier.padding(top = 8.dp, bottom = 4.dp),
        )
    }
}

@Composable
private fun AiSettings() {
    val c = LocalInk.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val engine by LocalAi.engine.collectAsState()
    val state by LocalAi.state.collectAsState()
    var importing by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(engine) { LocalAi.refresh(context) }
    // While a download runs, check on it every two seconds.
    LaunchedEffect(state) {
        if (state is AiState.Working) {
            delay(2000)
            LocalAi.refresh(context)
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        importing = "Copying the model file…"
        scope.launch {
            val ok = GemmaEngine.importFrom(context, uri) { bytes -> importing = "Copying the model file… ${bytes / 1_000_000} MB" }
            importing = null
            if (ok) {
                LocalAi.gemmaImported()
                Toasts.show("Gemma 4 is ready")
            } else {
                Toasts.show("That file didn't look like the Gemma 4 model")
            }
        }
    }
    Panel("On-device AI") {
        Text(
            "Reads what you type into foods and amounts, picks the closest database match, and writes the Health tab's suggestions. " +
                "It runs on this phone; nothing you log is sent anywhere. Nutrient numbers always come from the USDA database, not the model.",
            fontSize = 15.sp, lineHeight = 21.sp,
        )
        Choices(AiEngine.entries.map { it.label }, AiEngine.entries.indexOf(engine), { LocalAi.setEngine(context, AiEngine.entries[it]) }, Modifier.padding(top = 12.dp))
        val status = when (val s = state) {
            AiState.Checking -> "Checking…"
            AiState.Ready -> "${engine.label} is ready."
            AiState.Off -> "Off. Food lookups use the plain database search."
            is AiState.NeedsSetup -> s.message
            is AiState.Working -> s.message
            is AiState.Unavailable -> s.message
        }
        Text(importing ?: status, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.padding(top = 10.dp))
        val working = state as? AiState.Working
        if (working?.progress != null) Meter(working.progress, modifier = Modifier.padding(top = 8.dp))
        when (engine) {
            AiEngine.Nano -> {
                Fine("Gemini Nano is Google's on-device model, kept by Android's AICore service. Daily Facts asks it questions; the model never leaves the phone.", Modifier.padding(top = 8.dp))
                if (state is AiState.NeedsSetup) {
                    InkButton("Get Gemini Nano", modifier = Modifier.padding(top = 10.dp), onClick = { LocalAi.downloadNano(context, scope) })
                }
                if (state is AiState.Unavailable) {
                    InkButton("Check again", ghost = true, modifier = Modifier.padding(top = 10.dp), onClick = { scope.launch { LocalAi.refresh(context) } })
                }
            }
            AiEngine.Gemma -> {
                Fine(
                    "Gemma 4 E2B is Google's open model (Apache 2.0), run by the app itself with LiteRT-LM. It's a one-time download of about 2.6 GB from Hugging Face " +
                        "and needs that much free storage. The first answer after opening the app takes a few seconds while it loads.",
                    Modifier.padding(top = 8.dp),
                )
                SpacedRow(Modifier.padding(top = 10.dp)) {
                    when {
                        state is AiState.Ready -> InkButton("Delete model", ghost = true, onClick = { LocalAi.deleteGemma(context) })
                        state is AiState.Working -> InkButton("Cancel download", ghost = true, onClick = { LocalAi.cancelGemma(context) })
                        else -> {
                            InkButton("Download 2.6 GB", onClick = { LocalAi.downloadGemma(context) })
                            InkButton("Choose file", ghost = true, enabled = importing == null, onClick = { pick.launch(arrayOf("*/*")) })
                        }
                    }
                }
                if (state !is AiState.Ready && state !is AiState.Working) {
                    Fine("Already have gemma-4-E2B-it.litertlm from ${GemmaEngine.PAGE}? Use Choose file.", Modifier.padding(top = 8.dp))
                }
            }
            AiEngine.Off -> {}
        }
    }
}

@Composable
private fun HealthConnectSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by Repository.settings.collectAsState()
    val available = remember { runCatching { StepsSource.available(context) }.getOrDefault(false) }
    val sleepLauncher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { got ->
        if (SleepSource.permission in got) {
            Repository.setSleepSync(true)
            scope.launch {
                val n = Repository.syncSleep(context)
                Toasts.show(if (n == null) "Couldn't read sleep yet" else "Sleep connected")
            }
        } else {
            Toasts.show("Sleep access wasn't allowed")
        }
    }
    val stepsLauncher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { got ->
        if (StepsSource.permission in got) {
            Repository.setStepsSync(true)
            scope.launch { Repository.syncSteps(context, force = true) }
        } else {
            Toasts.show("Step access wasn't allowed")
        }
    }
    Panel("Health Connect") {
        if (!available) {
            Text("Health Connect isn't available on this phone.", fontSize = 15.sp)
            return@Panel
        }
        Text("Reads only; Daily Facts writes nothing to Health Connect.", fontSize = 15.sp, lineHeight = 21.sp)
        SettingRow(
            "Steps", "Fills in each day's steps from your ring or phone.", settings.stepsSync,
            onOn = { stepsLauncher.launch(setOf(StepsSource.permission)) }, onOff = { Repository.setStepsSync(false) },
        )
        SettingRow(
            "Sleep", "Lets the Health tab notice short nights, which raise next-day hunger.", settings.sleepSync,
            onOn = { sleepLauncher.launch(setOf(SleepSource.permission)) }, onOff = { Repository.setSleepSync(false) },
        )
    }
}

@Composable
private fun SettingRow(title: String, detail: String, on: Boolean, onOn: () -> Unit, onOff: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontWeight = FontWeight.Black, fontSize = 16.sp)
            Fine(detail)
        }
        InkButton(if (on) "On" else "Connect", ghost = on, onClick = { if (on) onOff() else onOn() })
    }
}

@Composable
private fun DataSettings() {
    val c = LocalInk.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var paste by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }

    fun doImport(text: String) {
        note = runCatching { Repository.importJson(text) }.getOrElse { "That doesn't look like Daily Facts data." }
    }

    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val json = Repository.exportJson()
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) } != null }.getOrDefault(false)
            }
            note = if (ok) "Exported your log." else "Couldn't write that file."
        }
    }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
            }
            if (text == null) note = "Couldn't read that file." else doImport(text)
        }
    }

    Panel("Your data") {
        Text(
            "Your log lives only in this app on this phone. Android backup is off for it, so export a copy now and then. " +
                "The only things that use the internet: a barcode lookup sends the barcode number to Open Food Facts, and the optional Gemma download.",
            fontSize = 15.sp,
            lineHeight = 21.sp,
        )
        SpacedRow(Modifier.padding(top = 10.dp)) {
            InkButton("Export", ghost = true, onClick = { saveFile.launch("daily-facts-${LocalDate.now()}.json") })
            InkButton("Import file", ghost = true, onClick = { openFile.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) })
        }
        Text("From the web version", fontWeight = FontWeight.Black, fontSize = 15.sp, modifier = Modifier.padding(top = 18.dp))
        Fine("On the web page, Plan → Copy all data as JSON, then paste it here. Days you've already logged here are kept.", Modifier.padding(top = 4.dp))
        Field(paste, { paste = it }, "Paste data", Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = false, minLines = 3, imeAction = ImeAction.Default)
        InkButton("Import pasted data", enabled = paste.isNotBlank(), modifier = Modifier.padding(top = 10.dp), onClick = {
            doImport(paste)
            paste = ""
        })
        note?.let { Text(it, fontSize = 14.sp, color = c.mute, modifier = Modifier.padding(top = 8.dp)) }
    }
}
