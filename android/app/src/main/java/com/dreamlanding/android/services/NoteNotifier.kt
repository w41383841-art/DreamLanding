package com.dreamlanding.android.services

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.dreamlanding.android.MainActivity
import com.dreamlanding.android.R
import com.dreamlanding.android.data.CompanionNote
import com.dreamlanding.android.data.ConfigStore

object NoteNotifier {
    const val CHANNEL_NOTES = "guichu_companion_notes"
    const val CHANNEL_SERVICE = "guichu_background_sync"
    private const val NOTE_NOTIFICATION_SYLUS_ID = 4101
    private const val NOTE_NOTIFICATION_CALEB_ID = 4102
    private const val STUDY_NOTIFICATION_ID = 4201

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (mgr.getNotificationChannel(CHANNEL_NOTES) == null) {
                mgr.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_NOTES,
                        "小纸条与关怀消息",
                        NotificationManager.IMPORTANCE_HIGH
                    ).apply {
                        description = "秦彻的主动小纸条、见面与书房提醒"
                        enableVibration(true)
                    }
                )
            }
            if (mgr.getNotificationChannel(CHANNEL_SERVICE) == null) {
                mgr.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_SERVICE,
                        "归处后台接收",
                        NotificationManager.IMPORTANCE_MIN
                    ).apply {
                        description = "保持轻量接收小纸条与家园提醒"
                        setShowBadge(false)
                    }
                )
            }
        }
    }

    fun checkAndNotify(context: Context, config: ConfigStore, note: CompanionNote?, senderHint: String? = null) {
        if (!config.noteNotificationsEnabled || note == null || note.message.isBlank()) return
        val key = "${note.updatedAt}|${note.message.take(32)}"
        val lastKey = config.lastNotifiedNoteKey
        if (key == lastKey) return
        // First time seeing a note ever: save it silently so opening app doesn't spam an old note
        if (lastKey.isBlank()) {
            config.lastNotifiedNoteKey = key
            return
        }
        config.lastNotifiedNoteKey = key

        val sender = config.companionName.ifBlank { "秦彻" }
        val notifId = NOTE_NOTIFICATION_SYLUS_ID
        val bodyText = if (config.privacyLockscreenNotifications) {
            "${sender}留了一张新小纸条 · 点击查看"
        } else {
            note.message
        }
        showNotification(
            context = context,
            notifId = notifId,
            title = "$sender · 小纸条",
            body = bodyText,
            deepLink = "guichu://home"
        )
    }

    fun notifyStudyUpdate(context: Context, config: ConfigStore, sectionLabel: String = "书房") {
        if (!config.noteNotificationsEnabled) return
        showNotification(
            context = context,
            notifId = STUDY_NOTIFICATION_ID,
            title = "归处 · $sectionLabel",
            body = "书房有新的更新 · 点击查看",
            deepLink = "guichu://study"
        )
    }

    fun clearAllNoteNotifications(context: Context) {
        try {
            val mgr = NotificationManagerCompat.from(context)
            mgr.cancel(NOTE_NOTIFICATION_SYLUS_ID)
            mgr.cancel(NOTE_NOTIFICATION_CALEB_ID)
        } catch (_: Exception) {
        }
    }

    private fun showNotification(
        context: Context,
        notifId: Int,
        title: String,
        body: String,
        deepLink: String
    ) {
        ensureChannels(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(AppRouter.EXTRA_DEEP_LINK, deepLink)
        }
        val pending = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, CHANNEL_NOTES)
            .setSmallIcon(R.drawable.ic_launcher_dream)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(notifId, notif)
        } catch (_: SecurityException) {
        }
    }
}
