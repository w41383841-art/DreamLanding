package com.dreamlanding.android.services

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.dreamlanding.android.R
import com.dreamlanding.android.data.ConfigStore
import com.dreamlanding.android.data.DreamApiClient
import com.dreamlanding.android.data.LocalCacheStore
import com.dreamlanding.android.widget.DreamWidgetProvider
import kotlinx.coroutines.*

/**
 * Lightweight background poller that replaces WxPusher.
 * Checks DreamLanding /api/state/summary every 90s and raises a native Android
 * notification whenever a new companion note arrives from Qin Che or Caleb.
 */
class NotePollService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        NoteNotifier.ensureChannels(this)
        val notif = NotificationCompat.Builder(this, NoteNotifier.CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_launcher_dream)
            .setContentTitle("归处正在后台接收小纸条")
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(9001, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(9001, notif)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (pollJob?.isActive != true) {
            pollJob = scope.launch {
                val config = ConfigStore(this@NotePollService)
                val cache = LocalCacheStore(this@NotePollService)
                val api = DreamApiClient(config, cache)
                while (isActive) {
                    if (config.isConfigured() && config.noteNotificationsEnabled) {
                        try {
                            val summary = api.fetchSummary()
                            NoteNotifier.checkAndNotify(
                                this@NotePollService,
                                config,
                                summary.note,
                                summary.duty?.onDuty
                            )
                            DreamWidgetProvider.refreshAll(this@NotePollService)
                        } catch (_: Exception) {
                        }
                    }
                    delay(90_000L)
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        pollJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun startIfEnabled(context: Context, config: ConfigStore) {
            if (!config.noteNotificationsEnabled || !config.isConfigured()) return
            try {
                ContextCompat.startForegroundService(context, Intent(context, NotePollService::class.java))
            } catch (_: Exception) {
            }
        }
    }
}
