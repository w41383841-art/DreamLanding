package com.dreamlanding.android.services

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.dreamlanding.android.data.ConfigStore
import com.dreamlanding.android.data.DreamApiClient
import com.dreamlanding.android.widget.DreamWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SmsPickupReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val config = ConfigStore(context)
        if (!config.smsAutoCapture || !config.isConfigured()) return

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        val fullBody = messages.joinToString("") { it.messageBody.orEmpty() }.trim()
        if (!SmsInboxScanner.isCandidatePickupText(fullBody)) return

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val api = DreamApiClient(config)
                val res = api.ingestSmsText(fullBody, source = "sms_android")
                val created = res.optInt("created", 0)
                val matched = res.optInt("matched", 0)
                config.lastSmsCaptureStatus = "实时短信命中 $matched 条，新增 $created 条"
                api.fetchSummary()
                DreamWidgetProvider.refreshAll(context)
            } catch (e: Exception) {
                config.lastSmsCaptureStatus = "实时短信上报失败：${e.message ?: "未知错误"}"
            } finally {
                pending.finish()
            }
        }
    }
}
