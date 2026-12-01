package io.github.bags156.dailyfacts

import android.app.Application
import io.github.bags156.dailyfacts.ai.LocalAi
import io.github.bags156.dailyfacts.data.Repository
import io.github.bags156.dailyfacts.food.Barcodes

class DailyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Repository.init(this)
        LocalAi.init(this)
        Barcodes.init(this)
    }
}
