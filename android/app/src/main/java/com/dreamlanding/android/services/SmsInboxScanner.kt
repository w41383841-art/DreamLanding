package com.dreamlanding.android.services

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.core.content.ContextCompat
import com.dreamlanding.android.data.ConfigStore
import com.dreamlanding.android.data.DreamApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class SmsScanResult(
    val scanned: Int,
    val matched: Int,
    val created: Int,
    val message: String
)

object SmsInboxScanner {

    val parcelKeywords = listOf(
        "取件", "提货", "取货", "驿站", "快递", "包裹",
        "丰巢", "菜鸟", "兔喜", "快宝", "近邻宝", "速递易",
        "熊猫快收", "韵达超市", "妈妈驿站", "邮侠", "架空层", "快递柜", "代收点", "自提", "货架"
    )

    private val explicitPickupKeywords = listOf(
        "取件码", "提货码", "取货码", "取件密码", "开箱码", "出库码", "丰巢", "菜鸟驿站", "兔喜", "邮侠"
    )

    private val otpBlacklist = listOf("验证码", "校验码", "动态码", "登录密码", "重置密码", "找回密码")

    fun isCandidatePickupText(text: String): Boolean {
        val cleaned = text.trim()
        if (cleaned.isBlank()) return false
        if (parcelKeywords.none { cleaned.contains(it) }) return false
        val hasExplicit = explicitPickupKeywords.any { cleaned.contains(it) }
        if (!hasExplicit && otpBlacklist.any { cleaned.contains(it) }) return false
        return true
    }

    fun hasReadSmsPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_SMS
        ) == PackageManager.PERMISSION_GRANTED
    }

    suspend fun scanRecentInbox(
        context: Context,
        config: ConfigStore,
        api: DreamApiClient,
        hoursBack: Long = 72L
    ): SmsScanResult = withContext(Dispatchers.IO) {
        if (!config.isConfigured()) {
            return@withContext SmsScanResult(0, 0, 0, "未配置服务端连接")
        }
        if (!hasReadSmsPermission(context)) {
            return@withContext SmsScanResult(0, 0, 0, "缺少「读取短信」权限，请先去设置里授权")
        }

        val cutoffMs = System.currentTimeMillis() - hoursBack * 3600_000L
        val projection = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE
        )
        var scanned = 0
        var matchedTotal = 0
        var createdTotal = 0
        val seenIds = config.getScannedSmsIds()
        val newlyScanned = mutableSetOf<String>()
        var lastError: String? = null

        try {
            context.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                projection,
                "${Telephony.Sms.DATE} >= ?",
                arrayOf(cutoffMs.toString()),
                "${Telephony.Sms.DATE} DESC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(Telephony.Sms._ID)
                val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
                while (cursor.moveToNext() && scanned < 200) {
                    val id = if (idIdx >= 0) cursor.getString(idIdx).orEmpty() else ""
                    val body = if (bodyIdx >= 0) cursor.getString(bodyIdx).orEmpty().trim() else ""
                    if (body.isBlank()) continue
                    scanned++
                    if (id.isNotBlank() && id in seenIds) continue
                    if (!isCandidatePickupText(body)) continue

                    try {
                        val res = api.ingestSmsText(body, source = "sms_scan_android")
                        val matched = res.optInt("matched", 0)
                        val created = res.optInt("created", 0)
                        matchedTotal += matched
                        createdTotal += created
                        if (id.isNotBlank() && matched > 0) {
                            newlyScanned.add(id)
                        }
                    } catch (e: Exception) {
                        lastError = e.message ?: "上传失败"
                    }
                }
            }
        } catch (e: Exception) {
            val msg = "读取短信失败：${e.message ?: "未知错误"}"
            config.lastSmsCaptureStatus = msg
            return@withContext SmsScanResult(scanned, matchedTotal, createdTotal, msg)
        }

        if (newlyScanned.isNotEmpty()) {
            config.addScannedSmsIds(newlyScanned)
        }

        val summaryMsg = when {
            createdTotal > 0 -> "扫描 $scanned 条短信，新抓到 $createdTotal 条取件码"
            matchedTotal > 0 -> "扫描 $scanned 条短信，命中 $matchedTotal 条（均已入库）"
            lastError != null -> "扫描 $scanned 条短信，但上报失败：$lastError"
            else -> "扫描近 ${hoursBack} 小时 $scanned 条短信，暂未发现新取件码"
        }
        config.lastSmsCaptureStatus = summaryMsg
        SmsScanResult(scanned, matchedTotal, createdTotal, summaryMsg)
    }
}
