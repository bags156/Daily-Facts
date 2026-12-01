package io.github.bags156.dailyfacts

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
import io.github.bags156.dailyfacts.ui.AppRoot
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
     * a stand-in for the AI (the emulator has no Gemini Nano), `--es tab health` picks a tab.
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
                }.onFailure { android.util.Log.e("DailyFacts", "demo enrich failed", it) }
            }
        }
        i.getStringExtra("tab")?.let { t -> Tab.entries.firstOrNull { it.name.equals(t, ignoreCase = true) }?.let { Nav.tab = it } }
    }

    override fun onResume() {
        super.onResume()
        Nav.rollToday()
        lifecycleScope.launch {
            LocalAi.refresh(this@MainActivity)
            Repository.syncSteps(this@MainActivity)
            Repository.syncSleep(this@MainActivity)
        }
    }
}
