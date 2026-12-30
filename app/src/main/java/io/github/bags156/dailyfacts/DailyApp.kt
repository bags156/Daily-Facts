package io.github.bags156.dailyfacts

import android.app.Application
import io.github.bags156.dailyfacts.ai.Diag
import io.github.bags156.dailyfacts.ai.LocalAi
import io.github.bags156.dailyfacts.data.Repository
import io.github.bags156.dailyfacts.food.Barcodes
import io.github.bags156.dailyfacts.food.Foods
import io.github.bags156.dailyfacts.notify.Reminders
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class DailyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Repository.init(this)
        io.github.bags156.dailyfacts.plan.MealPlans.init(this)
        Diag.init(this)
        LocalAi.init(this)
        Barcodes.init(this)
        io.github.bags156.dailyfacts.food.SearchKey.init(this)
        Reminders.scheduleAll(this)
        // Load the food table in the background now, so the first lookup doesn't wait for it.
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch { runCatching { Foods.get(this@DailyApp) } }
    }
}
