package io.github.bags156.dailyfacts

import android.app.Application
import io.github.bags156.dailyfacts.data.Repository

class DailyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Repository.init(this)
    }
}
