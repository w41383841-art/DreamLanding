package com.dreamlanding.android.services

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.dreamlanding.android.data.ConfigStore
import com.dreamlanding.android.data.DreamApiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SleepSignalReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val config = ConfigStore(context)
        if (!config.sleepAutoSignal || !config.isConfigured()) return

        val event = when (intent.action) {
            Intent.ACTION_SCREEN_OFF -> "screen_lock"
            Intent.ACTION_USER_PRESENT -> "phone_active"
            Intent.ACTION_POWER_CONNECTED -> "charging_start"
            Intent.ACTION_POWER_DISCONNECTED -> "charging_end"
            else -> return
        }

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                DreamApiClient(config).sendSleepSignal(event, source = "android")
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }
    }
}
