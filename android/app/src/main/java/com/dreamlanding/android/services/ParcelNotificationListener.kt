package com.dreamlanding.android.services

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.dreamlanding.android.data.ConfigStore
import com.dreamlanding.android.data.DreamApiClient
import com.dreamlanding.android.widget.DreamWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ParcelNotificationListener : NotificationListenerService() {

    private val watchPackages = setOf(
        "com.cainiao.wireless",             // 菜鸟
        "com.taobao.taobao",                // 淘宝
        "com.xunmeng.pinduoduo",            // 拼多多
        "com.jingdong.app.mall",            // 京东
        "com.sf.activity",                  // 顺丰
        "com.tencent.mm",                   // 微信服务通知
        "com.eg.android.AlipayGphone",      // 支付宝
        "com.android.mms",                  // 小米/系统短信
        "com.miui.sms",                     // MIUI/澎湃短信
        "com.google.android.apps.messaging" // Google Messages
    )

    private var lastHash = 0
    private var lastSentAt = 0L

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val item = sbn ?: return
        val pkg = item.packageName ?: return
        if (pkg !in watchPackages) return

        val config = ConfigStore(this)
        if (!config.notifAutoCapture || !config.isConfigured()) return

        val extras = item.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val combined = listOf(title, bigText.ifBlank { text }).filter { it.isNotBlank() }.joinToString(" ").trim()
        if (!SmsInboxScanner.isCandidatePickupText(combined)) return

        // Simple dedup within 2 minutes
        val hash = combined.hashCode()
        val now = System.currentTimeMillis()
        if (hash == lastHash && now - lastSentAt < 120_000L) return
        lastHash = hash
        lastSentAt = now

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val api = DreamApiClient(config)
                val res = api.ingestSmsText(combined, source = "notif_android")
                val created = res.optInt("created", 0)
                val matched = res.optInt("matched", 0)
                config.lastSmsCaptureStatus = "通知栏命中 $matched 条，新增 $created 条"
                api.fetchSummary()
                DreamWidgetProvider.refreshAll(this@ParcelNotificationListener)
            } catch (e: Exception) {
                config.lastSmsCaptureStatus = "通知栏上报失败：${e.message ?: "未知错误"}"
            }
        }
    }
}
