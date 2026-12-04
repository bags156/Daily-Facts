package io.github.bags156.dailyfacts.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.PermissionController
import io.github.bags156.dailyfacts.BuildConfig
import io.github.bags156.dailyfacts.ai.AiEngine
import io.github.bags156.dailyfacts.ai.AiState
import io.github.bags156.dailyfacts.ai.AppScope
import io.github.bags156.dailyfacts.ai.Diag
import io.github.bags156.dailyfacts.ai.GemmaEngine
import io.github.bags156.dailyfacts.ai.GemmaModel
import io.github.bags156.dailyfacts.ai.LocalAi
import io.github.bags156.dailyfacts.data.Repository
import io.github.bags156.dailyfacts.food.Barcodes
import io.github.bags156.dailyfacts.food.SearchKey
import io.github.bags156.dailyfacts.food.SearchProvider
import io.github.bags156.dailyfacts.health.SleepSource
import io.github.bags156.dailyfacts.health.StepsSource
import io.github.bags156.dailyfacts.notify.MealSlot
import io.github.bags156.dailyfacts.notify.Reminders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@Composable
fun SettingsScreen() {
    val c = LocalInk.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 120.dp)) {
        item {
            ScreenTitle("Settings")
            Text("On-device AI models, what they're used for, barcodes, restaurant menus, Health Connect and your data.", color = c.mute, fontSize = 16.sp, lineHeight = 22.sp, modifier = Modifier.padding(top = 6.dp))
        }
        item { ReminderSettings() }
        item { AiSettings() }
        item { BarcodeSettings() }
        item { RestaurantSettings() }
        item { HealthConnectSettings() }
        item { DataSettings() }
        item { About() }
    }
}

@Composable
private fun AiSettings() {
    val c = LocalInk.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val engine by LocalAi.engine.collectAsState()
    val state by LocalAi.state.collectAsState()
    val diag by Diag.lines.collectAsState()
    var importing by remember { mutableStateOf<String?>(null) }
    var nanoFast by remember { mutableStateOf(LocalAi.nanoFast) }
    var nanoPreview by remember { mutableStateOf(LocalAi.nanoPreview) }
    var gemmaModel by remember { mutableStateOf(GemmaEngine.model) }
    var gpu by remember { mutableStateOf(LocalAi.gemmaGpu) }
    var lookups by remember { mutableStateOf(LocalAi.useForLookups) }
    var test by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    LaunchedEffect(engine, gemmaModel, nanoFast, nanoPreview) { LocalAi.refresh(context) }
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
                Toasts.show("Gemma 4 ${gemmaModel.name} is ready")
            } else {
                Toasts.show("That file didn't look like a Gemma 4 model")
            }
        }
    }
    Panel("On-device AI") {
        Text(
            "Reads what you type into foods and amounts, picks the closest database match, and writes the Health tab's suggestions. " +
                "It runs on this phone; nothing you log is sent anywhere. Nutrient numbers always come from the USDA database, not the model.",
            fontSize = 15.sp, lineHeight = 21.sp,
        )
        Label("Model")
        Choices(AiEngine.entries.map { it.label }, AiEngine.entries.indexOf(engine), {
            LocalAi.setEngine(context, AiEngine.entries[it])
            test = null
        })
        val status = when (val s = state) {
            AiState.Checking -> "Checking…"
            AiState.Ready -> when (engine) {
                AiEngine.Gemma -> "Gemma 4 ${gemmaModel.name} is ready" + if (GemmaEngine.loaded) " and loaded." else ". It loads into memory on first use."
                else -> "${engine.label} is ready."
            }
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
                Fine("Google's on-device model, kept by Android's AICore service. Daily Facts asks it questions; the model never leaves the phone.", Modifier.padding(top = 8.dp))
                Label("Version")
                Choices(listOf("Full", "Fast"), if (nanoFast) 1 else 0, {
                    nanoFast = it == 1
                    LocalAi.setNano(context, nanoFast, nanoPreview)
                })
                Fine("Full gives better answers. Fast replies sooner.", Modifier.padding(top = 4.dp))
                Label("Release")
                Choices(listOf("Stable", "Preview"), if (nanoPreview) 1 else 0, {
                    nanoPreview = it == 1
                    LocalAi.setNano(context, nanoFast, nanoPreview)
                })
                Fine("Preview is Google's newest Gemini Nano, when your phone offers it. It may need its own download.", Modifier.padding(top = 4.dp))
                if (state is AiState.NeedsSetup) {
                    InkButton("Get Gemini Nano", modifier = Modifier.padding(top = 10.dp), onClick = { LocalAi.downloadNano(context, scope) })
                }
                if (state is AiState.Unavailable) {
                    InkButton("Check again", ghost = true, modifier = Modifier.padding(top = 10.dp), onClick = { scope.launch { LocalAi.refresh(context) } })
                }
            }
            AiEngine.Gemma -> {
                Fine("Google's open model (Apache 2.0), run inside this app by LiteRT-LM. Downloaded once from Hugging Face.", Modifier.padding(top = 8.dp))
                Label("Size")
                Choices(GemmaModel.entries.map { it.label }, GemmaModel.entries.indexOf(gemmaModel), {
                    gemmaModel = GemmaModel.entries[it]
                    LocalAi.setGemmaModel(gemmaModel)
                })
                Fine(gemmaModel.note + if (GemmaEngine.installed(context, GemmaModel.entries.first { it != gemmaModel })) " The other size is also downloaded." else "", Modifier.padding(top = 4.dp))
                Label("Run on")
                Choices(listOf("GPU", "CPU"), if (gpu) 0 else 1, {
                    gpu = it == 0
                    LocalAi.setGemmaGpu(gpu)
                })
                Fine("The GPU answers several times faster. If Gemma ever closes the app, it switches itself to the CPU.", Modifier.padding(top = 4.dp))
                SpacedRow(Modifier.padding(top = 12.dp)) {
                    when {
                        state is AiState.Ready -> InkButton("Delete ${gemmaModel.name}", ghost = true, onClick = { LocalAi.deleteGemma(context) })
                        state is AiState.Working -> InkButton("Cancel download", ghost = true, onClick = { LocalAi.cancelGemma(context) })
                        else -> {
                            InkButton("Download", onClick = { LocalAi.downloadGemma(context) })
                            InkButton("Choose file", ghost = true, enabled = importing == null, onClick = { pick.launch(arrayOf("*/*")) })
                        }
                    }
                }
                if (state !is AiState.Ready && state !is AiState.Working) {
                    Fine("Already have ${gemmaModel.fileName}? Use Choose file. It's at ${gemmaModel.page}.", Modifier.padding(top = 8.dp))
                }
            }
            AiEngine.Off -> {}
        }

        if (engine != AiEngine.Off) {
            SettingRow(
                "Read food descriptions",
                "Let the model split what you type into foods and pick matches. Simple entries the database matches word for word (\"fried egg\", \"banana\") skip it either way. Off: plain database search, which is quicker.",
                lookups, onOn = { lookups = true; LocalAi.setUseForLookups(true) }, onOff = { lookups = false; LocalAi.setUseForLookups(false) },
            )
            if (engine == AiEngine.Gemma) {
                var preload by remember { mutableStateOf(LocalAi.gemmaPreload) }
                SettingRow(
                    "Load Gemma when the app opens",
                    "Gets the model into memory in the background, so lookups don't wait for it. Uses about 3 GB of memory while the app is open; Android may still close the app (and unload it) once you leave.",
                    preload, onOn = { preload = true; LocalAi.setGemmaPreload(true); LocalAi.warmUp(context) }, onOff = { preload = false; LocalAi.setGemmaPreload(false) },
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Test the model", fontWeight = FontWeight.Black, fontSize = 16.sp)
                    Fine("Asks it to read \"2 eggs and a coffee\" and times the answer.")
                }
                InkButton(if (testing) "Testing…" else "Test", ghost = true, enabled = !testing && state is AiState.Ready, onClick = {
                    testing = true
                    test = if (engine == AiEngine.Gemma && !GemmaEngine.loaded) "Loading Gemma 4 first…" else null
                    AppScope.scope.launch {
                        val t0 = System.currentTimeMillis()
                        val r = AppScope.within(120_000) { io.github.bags156.dailyfacts.ai.AiTasks.parseMeal(context, "2 eggs and a coffee") }
                        val ms = Diag.seconds(System.currentTimeMillis() - t0)
                        test = when {
                            r == null -> "No answer after $ms."
                            r.isFailure -> "Failed after $ms: ${r.exceptionOrNull()?.message}"
                            else -> "Answered in $ms: " + r.getOrNull().orEmpty().joinToString("; ") { "${it.amount?.let { a -> io.github.bags156.dailyfacts.food.FoodParser.num(a) } ?: ""} ${it.unit.orEmpty()} ${it.query}".trim() }.ifBlank { "nothing usable" }
                        }
                        Diag.log("Test: ${test.orEmpty()}")
                        testing = false
                    }
                })
            }
            test?.let { Text(it, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 8.dp)) }
        }

        if (diag.isNotEmpty()) {
            Label("Recent AI activity")
            diag.take(6).forEach { Fine(it, Modifier.padding(top = 2.dp)) }
        }
    }
}

@Composable
private fun ReminderSettings() {
    val c = LocalInk.current
    val context = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    var pendingSlot by remember { mutableStateOf<MealSlot?>(null) }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        pendingSlot?.let { if (granted) Reminders.set(context, it, true) }
        if (!granted) Toasts.show("Notifications are off for Daily Facts. Turn them on in Android settings to get reminders.")
        pendingSlot = null
        version++
    }
    fun turnOn(slot: MealSlot) {
        if (Reminders.canNotify(context)) {
            Reminders.set(context, slot, true)
            version++
        } else {
            pendingSlot = slot
            askPermission.launch("android.permission.POST_NOTIFICATIONS")
        }
    }
    Panel("Meal reminders") {
        Text(
            "A notification at meal time, only if you haven't logged that meal yet, with the calories and protein you have left. Tapping it opens Today with that meal picked.",
            fontSize = 15.sp, lineHeight = 21.sp,
        )
        key(version) {
            Reminders.SLOTS.forEach { slot ->
                val on = Reminders.isOn(context, slot)
                val minutes = Reminders.minutes(context, slot)
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(slot.meal, fontWeight = FontWeight.Black, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    InkButton(Reminders.timeLabel(minutes), ghost = true, modifier = Modifier.padding(end = 10.dp), onClick = {
                        android.app.TimePickerDialog(context, { _, h, m ->
                            Reminders.set(context, slot, on || Reminders.canNotify(context), h * 60 + m)
                            if (!on && !Reminders.canNotify(context)) turnOn(slot)
                            version++
                        }, minutes / 60, minutes % 60, false).show()
                    })
                    InkButton(if (on) "On" else "Off", ghost = !on, onClick = {
                        if (on) {
                            Reminders.set(context, slot, false)
                            version++
                        } else {
                            turnOn(slot)
                        }
                    })
                }
                ReminderStatus(slot)
            }
        }
        val anyOn = Reminders.SLOTS.any { Reminders.isOn(context, it) }
        if (!anyOn) {
            Text("All reminders are off. Tap Off next to a meal to turn its reminder on.", color = c.cal, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))
        }
        key(version) {
            Reminders.ensureChannel(context)
            val blocked = !Reminders.canNotify(context) || !Reminders.appNotificationsOn(context)
            when {
                anyOn && blocked -> Problem("Notifications are off for Daily Facts in Android settings, so reminders can't show.", "Notification settings") {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                }
                anyOn && !Reminders.channelOn(context) -> Problem("The \"Meal reminders\" notification category is turned off in Android settings.", "Turn it on") {
                    context.startActivity(
                        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).putExtra(Settings.EXTRA_CHANNEL_ID, "meals"),
                    )
                }
            }
            if (anyOn && !Reminders.batteryUnrestricted(context)) {
                Problem(
                    "Battery optimization is on for Daily Facts, and OxygenOS can hold reminders back. Let it run in the background; " +
                        "on OnePlus, also check App info → Battery usage → Allow background activity.",
                    "Allow",
                ) {
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")))
                    }.onFailure {
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                    }
                }
            }
        }
        SpacedRow(Modifier.padding(top = 10.dp)) {
            InkButton("Send a test reminder", ghost = true, onClick = {
                if (Reminders.canNotify(context) && Reminders.appNotificationsOn(context) && Reminders.channelOn(context)) {
                    Reminders.test(context)
                    Toasts.show("Sent. If nothing appeared, notifications are blocked somewhere in Android settings.")
                } else {
                    Toasts.show("Notifications are off for Daily Facts, so a reminder can't show.")
                }
                version++
            })
        }
        Fine("Reminders skip a meal you've already logged that day.", Modifier.padding(top = 10.dp))
    }
    // Refresh the outcomes when coming back from Android settings.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) version++ }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
}

/** "Last: today 6:30 PM, skipped because dinner was already logged · Next: tomorrow 6:30 PM". */
@Composable
private fun ReminderStatus(slot: MealSlot) {
    val c = LocalInk.current
    val context = LocalContext.current
    fun whenText(t: java.time.LocalDateTime): String {
        val d = t.toLocalDate()
        val today = java.time.LocalDate.now()
        val day = when (d) {
            today -> "today"
            today.minusDays(1) -> "yesterday"
            today.plusDays(1) -> "tomorrow"
            else -> d.format(java.time.format.DateTimeFormatter.ofPattern("EEE MMM d", java.util.Locale.US))
        }
        return "$day ${Reminders.timeLabel(t.hour * 60 + t.minute)}"
    }
    val last = Reminders.last(context, slot)
    val lastText = last?.let { l ->
        "Last: ${whenText(l.at)}, " + when (l.outcome) {
            Reminders.Outcome.Shown -> "sent"
            Reminders.Outcome.Logged -> "skipped because ${slot.meal.lowercase()} was already logged"
            Reminders.Outcome.Blocked -> "not shown because notifications were off"
            Reminders.Outcome.Late -> "skipped because Android delivered it over 3 hours late"
        }
    }
    val next = Reminders.next(context, slot)?.let { "Next: ${whenText(it)}" }
    val text = listOfNotNull(lastText, next).joinToString(" · ")
    if (text.isNotEmpty()) {
        Text(
            text, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 2.dp),
            color = if (last?.outcome == Reminders.Outcome.Blocked || last?.outcome == Reminders.Outcome.Late) c.cal else c.mute,
        )
    }
}

/** Something stopping reminders, with the button that fixes it. */
@Composable
private fun Problem(text: String, action: String, onClick: () -> Unit) {
    val c = LocalInk.current
    Text(text, color = c.cal, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 10.dp))
    InkButton(action, ghost = true, modifier = Modifier.padding(top = 6.dp), onClick = { runCatching(onClick) })
}

@Composable
private fun Label(text: String) {
    Text(text, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
}

@Composable
private fun BarcodeSettings() {
    var online by remember { mutableStateOf(Barcodes.online) }
    var saved by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { saved = Barcodes.savedCount() }
    Panel("Barcodes") {
        SettingRow(
            "Look up new barcodes online", "Sends only the barcode number to Open Food Facts. Off: only products already saved on this phone scan.",
            online, onOn = { online = true; Barcodes.setOnline(true) }, onOff = { online = false; Barcodes.setOnline(false) },
        )
        Fine("$saved product${if (saved == 1) "" else "s"} saved on this phone.", Modifier.padding(top = 10.dp))
    }
}

@Composable
private fun RestaurantSettings() {
    val context = LocalContext.current
    var saved by remember { mutableStateOf(SearchKey.key) }
    var draft by remember { mutableStateOf("") }
    Panel("Restaurant menus") {
        Fine(
            "Type \"went to Wright's BBQ and got the Woo Pig\" and the app searches the web on your phone (DuckDuckGo, then Bing or Brave Search), " +
                "opens the menu, and finds the dish: no account needed. Search pages sometimes show a robot check, so a key for a web search " +
                "service is optional and more reliable. You can always share a menu page from your browser instead.",
            Modifier.padding(top = 4.dp),
        )
        val s = saved
        if (s != null) {
            Text(
                "${SearchProvider.forKey(s).label} key saved (ends in ${s.takeLast(4)})",
                fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(top = 10.dp),
            )
            Fine(
                "A search sends the restaurant, city and dish you typed to ${SearchProvider.forKey(s).label}, then the app reads the menu page itself. " +
                    "Nothing else leaves the phone. The key is stored only on this phone.",
                Modifier.padding(top = 4.dp),
            )
            InkButton("Remove key", ghost = true, modifier = Modifier.padding(top = 8.dp), onClick = {
                SearchKey.set(null)
                saved = null
            })
        } else {
            Field(draft, { draft = it.trim().take(200) }, "Web search key", Modifier.fillMaxWidth().padding(top = 8.dp), placeholder = "tvly-…", secret = true, onDone = {
                if (draft.length >= 8) { SearchKey.set(draft); saved = SearchKey.key; draft = "" }
            })
            SpacedRow(Modifier.padding(top = 8.dp)) {
                InkButton("Save key", enabled = draft.length >= 8, onClick = {
                    SearchKey.set(draft)
                    saved = SearchKey.key
                    draft = ""
                })
                InkButton("Get a free key", ghost = true, onClick = {
                    runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(SearchProvider.Tavily.signup))) }
                })
            }
            Fine(
                "Tavily's free plan has 1,000 searches a month with no card, and a lookup uses one. A Brave Search API key works too, " +
                    "but Brave needs a card on file (it includes \$5 of searches a month).",
                Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun About() {
    Panel("About") {
        Text("Daily Facts ${BuildConfig.VERSION_NAME}", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Fine(
            "Food data: USDA FoodData Central (public domain). Barcodes: Open Food Facts (open data). Menu search: Tavily or Brave, with your key. Targets: National Academies " +
                "dietary reference intakes. On-device AI: Gemini Nano via ML Kit, or Gemma 4 via LiteRT-LM. Source: github.com/bags156/Daily-Facts",
            Modifier.padding(top = 4.dp),
        )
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
            onOn = { stepsLauncher.launch(setOf(StepsSource.permission)) }, onOff = { Repository.setStepsSync(false) }, offLabel = "Connect",
        )
        SettingRow(
            "Sleep", "Lets the Health tab notice short nights, which raise next-day hunger.", settings.sleepSync,
            onOn = { sleepLauncher.launch(setOf(SleepSource.permission)) }, onOff = { Repository.setSleepSync(false) }, offLabel = "Connect",
        )
    }
}

@Composable
private fun SettingRow(title: String, detail: String, on: Boolean, onOn: () -> Unit, onOff: () -> Unit, offLabel: String = "Off") {
    Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontWeight = FontWeight.Black, fontSize = 16.sp)
            Fine(detail)
        }
        InkButton(if (on) "On" else offLabel, ghost = !on, onClick = { if (on) onOff() else onOn() })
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
