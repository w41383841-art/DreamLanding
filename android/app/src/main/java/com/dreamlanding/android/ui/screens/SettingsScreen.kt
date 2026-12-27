package com.dreamlanding.android.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dreamlanding.android.data.ConfigStore
import com.dreamlanding.android.data.DreamApiClient
import com.dreamlanding.android.services.DeviceTelemetry
import com.dreamlanding.android.services.HealthConnectReader
import com.dreamlanding.android.services.SmsInboxScanner
import com.dreamlanding.android.ui.theme.*
import com.dreamlanding.android.widget.DreamWidgetProvider
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    config: ConfigStore,
    api: DreamApiClient,
    onRequestPermissions: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var serverUrl by remember { mutableStateOf(config.serverUrl) }
    var token by remember { mutableStateOf(config.bearerToken) }
    var placeName by remember { mutableStateOf(config.defaultPlaceName) }
    var smsAuto by remember { mutableStateOf(config.smsAutoCapture) }
    var notifAuto by remember { mutableStateOf(config.notifAutoCapture) }
    var sleepAuto by remember { mutableStateOf(config.sleepAutoSignal) }
    var testResult by remember { mutableStateOf("") }
    var homeCoordText by remember {
        mutableStateOf(
            if (config.homeLat != null && config.homeLon != null) "已标定（250m 内判定为家）" else "未标定（在家时点下方按钮设置）"
        )
    }
    var smsDiagText by remember { mutableStateOf(config.lastSmsCaptureStatus) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgObsidian)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("连接与设置", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)

        Card(colors = CardDefaults.cardColors(containerColor = CardSurface), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("服务端连接", color = AccentCrimson, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = { serverUrl = it },
                    label = { Text("服务端地址 (Tailscale / 局域网)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text("Bearer Token") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = placeName,
                    onValueChange = { placeName = it },
                    label = { Text("当前位置标签（不上传原始 GPS）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            config.serverUrl = serverUrl
                            config.bearerToken = token
                            config.defaultPlaceName = placeName
                            config.smsAutoCapture = smsAuto
                            config.notifAutoCapture = notifAuto
                            config.sleepAutoSignal = sleepAuto
                            testResult = "已保存配置"
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCrimsonDark)
                    ) { Text("保存") }

                    OutlinedButton(onClick = {
                        config.serverUrl = serverUrl
                        config.bearerToken = token
                        scope.launch {
                            testResult = "正在测试…"
                            try {
                                val ok = api.healthCheck()
                                if (!ok) {
                                    testResult = "健康检查异常"
                                    return@launch
                                }
                                val summary = api.fetchSummary()
                                DreamWidgetProvider.refreshAll(context)
                                testResult = "连接成功！待取包裹 ${summary.pendingParcelsCount}，待办 ${summary.pendingTodosCount}"
                            } catch (e: Exception) {
                                testResult = "连接失败：${e.message}"
                            }
                        }
                    }) { Text("测试连接") }
                }
                if (testResult.isNotBlank()) {
                    Text(testResult, color = if (testResult.startsWith("连接成功")) StatusOk else AccentAmber, fontSize = 12.sp)
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = CardSurface), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("自动采集开关", color = AccentCrimson, fontWeight = FontWeight.SemiBold)
                SwitchRow("短信自动抓取件码", "收到快递短信自动识别并入库", smsAuto) {
                    smsAuto = it
                    config.smsAutoCapture = it
                }
                SwitchRow("通知栏自动抓取件码", "监听菜鸟/淘宝/拼多多/微信通知", notifAuto) {
                    notifAuto = it
                    config.notifAutoCapture = it
                }
                SwitchRow("自动睡眠推断信号", "锁屏/解锁/充电状态上报", sleepAuto) {
                    sleepAuto = it
                    config.sleepAutoSignal = it
                }
                HorizontalDivider(color = DividerSubtle)
                Text("家的位置标定：$homeCoordText", color = TextMuted, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        scope.launch {
                            val loc = DeviceTelemetry.getFreshLocation(context)
                            if (loc == null) {
                                homeCoordText = "定位获取失败，请确认已开启定位权限与 GPS"
                                return@launch
                            }
                            config.homeLat = loc.latitude
                            config.homeLon = loc.longitude
                            config.defaultPlaceName = "家"
                            placeName = "家"
                            homeCoordText = "已标定（250m 内判定为家，出门自动切换）"
                        }
                    }) { Text("把当前位置设为家", fontSize = 12.sp) }
                    if (config.homeLat != null) {
                        TextButton(onClick = {
                            config.homeLat = null
                            config.homeLon = null
                            homeCoordText = "已清除标定"
                        }) { Text("清除", color = TextMuted, fontSize = 12.sp) }
                    }
                }
                OutlinedButton(onClick = {
                    scope.launch {
                        smsDiagText = "正在扫描近 72 小时短信…"
                        val res = SmsInboxScanner.scanRecentInbox(context, config, api, hoursBack = 72L)
                        smsDiagText = res.message
                        DreamWidgetProvider.refreshAll(context)
                    }
                }) { Text("立即扫描近 72 小时取件短信", fontSize = 12.sp) }
                if (smsDiagText.isNotBlank()) {
                    Text("短信诊断：$smsDiagText", color = TextMuted, fontSize = 11.sp, lineHeight = 16.sp)
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = CardSurface), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("小米 17（澎湃OS）权限与保活", color = AccentAmber, fontWeight = FontWeight.SemiBold)
                Text(
                    "1. 点击下方授权短信、位置、通知权限\n2. 打开「通知使用权」勾选梦境登陆\n3. 应用信息 → 省电策略设为「无限制」并开启「自启动」\n4. 多任务卡片下滑锁定，防系统杀后台",
                    color = TextMuted,
                    fontSize = 12.sp,
                    lineHeight = 19.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onRequestPermissions) { Text("申请基础权限") }
                    OutlinedButton(onClick = {
                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    }) { Text("通知使用权") }
                }
                OutlinedButton(onClick = {
                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = android.net.Uri.parse("package:${context.packageName}")
                    }
                    context.startActivity(intent)
                }) { Text("打开应用信息（省电/自启动）") }
                OutlinedButton(onClick = {
                    HealthConnectReader.openHealthConnectSettings(context)
                }) { Text("授权 Health Connect（手环步数/心率/睡眠）") }
            }
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = TextPrimary, fontSize = 14.sp)
            Text(subtitle, color = TextMuted, fontSize = 11.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
