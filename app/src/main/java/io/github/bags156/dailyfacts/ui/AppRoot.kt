package io.github.bags156.dailyfacts.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bags156.dailyfacts.data.Repository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalDate

enum class Tab(val label: String) { Today("Today"), Health("Health"), Progress("Progress"), Meals("Meals"), Plan("Plan"), Settings("Settings") }

/** Which tab and day are showing. Kept outside composition so it survives rotation. */
object Nav {
    var tab by mutableStateOf(Tab.Today)
    var day by mutableStateOf(LocalDate.now())
    private var lastToday = LocalDate.now()

    /** Set when a meal reminder is tapped; the Log food card picks that meal and clears it. */
    var mealRequest by mutableStateOf<String?>(null)

    fun openMeal(meal: String) {
        tab = Tab.Today
        day = LocalDate.now()
        lastToday = day
        mealRequest = meal
    }

    /** After midnight, a screen that was on "today" moves to the new today. */
    fun rollToday() {
        val t = LocalDate.now()
        if (t != lastToday) {
            if (day == lastToday) day = t
            lastToday = t
        }
    }
}

data class ToastMsg(val text: String, val undo: (() -> Unit)?, val id: Long = System.nanoTime())

object Toasts {
    val current = MutableStateFlow<ToastMsg?>(null)
    fun show(text: String, undo: (() -> Unit)? = null) {
        current.value = ToastMsg(text, undo)
    }
}

@Composable
fun AppRoot() {
    val data by Repository.data.collectAsState()
    val tab = if (data.profile == null && Nav.tab != Tab.Settings) Tab.Plan else Nav.tab
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            TabBar(tab, locked = data.profile == null)
            Box(Modifier.weight(1f)) {
                when (tab) {
                    Tab.Today -> TodayScreen(data)
                    Tab.Health -> HealthScreen(data)
                    Tab.Progress -> ProgressScreen(data)
                    Tab.Meals -> MealsScreen(data)
                    Tab.Plan -> PlanScreen(data)
                    Tab.Settings -> SettingsScreen()
                }
            }
        }
        ToastHost(Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun TabBar(current: Tab, locked: Boolean) {
    val c = LocalInk.current
    Column(Modifier.fillMaxWidth().background(c.bg)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Tab.entries.forEach { t ->
                val on = t == current
                Column(
                    Modifier
                        .width(IntrinsicSize.Max)
                        .selectable(selected = on, enabled = !locked || t == Tab.Plan || t == Tab.Settings, role = Role.Tab) {
                            Nav.tab = t
                            if (t == Tab.Today) Nav.rollToday()
                        }
                        .padding(end = 16.dp),
                ) {
                    Text(
                        t.label,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = if (on) c.ink else if (locked && t != Tab.Plan && t != Tab.Settings) c.edge else c.mute,
                        modifier = Modifier.padding(top = 14.dp, bottom = 10.dp),
                    )
                    Box(Modifier.fillMaxWidth().height(4.dp).background(if (on) c.cal else c.bg))
                }
            }
        }
        Rule(1.dp, c.edge)
    }
}

@Composable
private fun ToastHost(modifier: Modifier) {
    val msg by Toasts.current.collectAsState()
    val m = msg ?: return
    LaunchedEffect(m.id) {
        delay(6000)
        if (Toasts.current.value?.id == m.id) Toasts.current.value = null
    }
    val c = LocalInk.current
    Row(
        modifier
            .padding(16.dp)
            .fillMaxWidth()
            .background(c.ink)
            .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(m.text, color = c.bg, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
        val undo = m.undo
        if (undo != null) {
            Box(
                Modifier
                    .heightIn(min = 44.dp)
                    .background(c.bg)
                    .selectable(selected = false, role = Role.Button) {
                        undo()
                        Toasts.current.value = null
                    }
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) { Text("Undo", color = c.ink, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 12.dp)) }
        }
    }
}
