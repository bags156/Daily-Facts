package io.github.bags156.dailyfacts

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import io.github.bags156.dailyfacts.ai.DemoAi
import io.github.bags156.dailyfacts.ai.LocalAi
import io.github.bags156.dailyfacts.data.Demo
import io.github.bags156.dailyfacts.data.Repository
import io.github.bags156.dailyfacts.food.DemoFoods
import io.github.bags156.dailyfacts.food.Foods
import io.github.bags156.dailyfacts.notify.Reminders
import io.github.bags156.dailyfacts.food.Web
import io.github.bags156.dailyfacts.ui.AppRoot
import io.github.bags156.dailyfacts.ui.FoodLog
import io.github.bags156.dailyfacts.ui.DailyTheme
import io.github.bags156.dailyfacts.ui.LocalInk
import io.github.bags156.dailyfacts.ui.Nav
import io.github.bags156.dailyfacts.ui.Tab
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (BuildConfig.DEBUG) applyDebugExtras()
        openFromReminder(intent)
        openShared(intent, savedInstanceState != null)
        setContent {
            DailyTheme {
                Surface(Modifier.fillMaxSize(), color = LocalInk.current.bg) {
                    Box(Modifier.fillMaxSize().safeDrawingPadding()) { AppRoot() }
                }
            }
        }
    }

    /**
     * Debug builds only (scripts/screenshots.sh): `--es demo 1` loads sample data with database nutrients and
     * a stand-in for the AI (the emulator has no Gemini Nano), `--es tab health` picks a tab, and the Meals tab
     * gets a plan for the sample profile.
     */
    private fun applyDebugExtras() {
        val i = intent ?: return
        if (i.getStringExtra("demo") != null) {
            Repository.enterDemo()
            LocalAi.fake = { prompt -> DemoAi.answer(prompt) }
            lifecycleScope.launch {
                runCatching {
                    val db = Foods.get(this@MainActivity)
                    val enriched = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { DemoFoods.enrich(Demo.build(), db) }
                    Repository.enterDemo(enriched)
                    android.util.Log.i("DailyFacts", "demo data enriched")
                    io.github.bags156.dailyfacts.plan.MealPlans.enterDemo(this@MainActivity, enriched)
                }.onFailure { android.util.Log.e("DailyFacts", "demo enrich failed", it) }
            }
        }
        i.getStringExtra("tab")?.let { t -> Tab.entries.firstOrNull { it.name.equals(t, ignoreCase = true) }?.let { Nav.tab = it } }
        // `--es meals list` scrolls the Meals tab to the shopping list; `--es meals Dinner-0` opens that recipe.
        i.getStringExtra("meals")?.let { io.github.bags156.dailyfacts.plan.MealPlans.debugView = it }
        i.getStringExtra("food")?.let { text ->
            lifecycleScope.launch {
                kotlinx.coroutines.delay(3000)
                FoodLog.lookUp(this@MainActivity, text)
            }
        }
        i.getStringExtra("remind")?.let { key ->
            lifecycleScope.launch {
                kotlinx.coroutines.delay(4000)
                Reminders.fire(this@MainActivity, key, force = true)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openFromReminder(intent)
        openShared(intent, false)
    }

    /** A page shared from the browser: read it as a restaurant menu. Text without a link fills in the restaurant box. */
    private fun openShared(i: Intent?, restored: Boolean) {
        if (restored || i?.action != Intent.ACTION_SEND) return
        val text = i.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        val subject = i.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
        Nav.tab = Tab.Today
        Nav.day = java.time.LocalDate.now()
        val url = Web.firstUrl(text) ?: Web.firstUrl(subject)
        FoodLog.stop()
        val dish = if (BuildConfig.DEBUG) i.getStringExtra("dish").orEmpty() else ""
        if (url != null) FoodLog.readPage(this, url, dish) else FoodLog.openRestaurant(place = (subject.ifBlank { text }).take(120).trim())
        // Handled once; turning the phone shouldn't read it again.
        i.action = null
    }

    /** A meal reminder was tapped: show today with that meal selected. */
    private fun openFromReminder(i: Intent?) {
        i?.getStringExtra(Reminders.EXTRA_MEAL)?.let { Nav.openMeal(it) }
    }

    override fun onResume() {
        super.onResume()
        Nav.rollToday()
        lifecycleScope.launch {
            LocalAi.refresh(this@MainActivity)
            LocalAi.warmUp(this@MainActivity)
            Repository.syncSteps(this@MainActivity)
            Repository.syncSleep(this@MainActivity)
        }
    }
}
