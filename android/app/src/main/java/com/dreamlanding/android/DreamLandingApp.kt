package com.dreamlanding.android

import android.app.Application
import android.content.Intent
import android.content.IntentFilter
import com.dreamlanding.android.data.ConfigStore
import com.dreamlanding.android.data.DreamApiClient
import com.dreamlanding.android.services.SleepSignalReceiver

class DreamLandingApp : Application() {
    lateinit var config: ConfigStore
        private set
    lateinit var api: DreamApiClient
        private set

    override fun onCreate() {
        super.onCreate()
        config = ConfigStore(this)
        api = DreamApiClient(config)

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        registerReceiver(SleepSignalReceiver(), filter)
    }
}
