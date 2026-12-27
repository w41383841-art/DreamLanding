package com.dreamlanding.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dreamlanding.android.data.ConfigStore
import com.dreamlanding.android.data.DreamApiClient
import com.dreamlanding.android.data.SmartHomeDevice
import com.dreamlanding.android.data.SmartHomeRoomsState
import com.dreamlanding.android.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun SmartHomeScreen(config: ConfigStore, api: DreamApiClient) {
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<SmartHomeRoomsState?>(null) }
    var statusMsg by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }

    fun load() {
        if (!config.isConfigured()) {
            statusMsg = "请先在设置中配置服务端地址与 Token"
            return
        }
        scope.launch {
            loading = true
            try {
                state = api.fetchSmartHomeRooms()
                statusMsg = ""
            } catch (e: Exception) {
                statusMsg = e.message ?: "加载家居状态失败"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { load() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgObsidian)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("小窝家居", color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text("米家 · Home Assistant 实时同步", color = TextMuted, fontSize = 12.sp)
            }
            Surface(
                onClick = { load() },
                shape = CircleShape,
                color = CardSurface,
                tonalElevation = 1.dp,
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = TextPrimary, modifier = Modifier.size(20.dp))
                }
            }
        }

        // Quick all lights off banner
        PastelStripedCard(
            baseColor = PastelWarmGold,
            stripeColor = PastelWarmGoldStripe,
            borderColor = Color(0x28B38653)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("晚安快捷操作", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("通过安全门禁一键关闭全屋在线灯光", color = TextMuted, fontSize = 12.sp)
                }
                Button(
                    onClick = {
                        scope.launch {
                            try {
                                api.allLightsOff()
                                statusMsg = "已发送全屋关灯指令"
                                load()
                            } catch (e: Exception) {
                                statusMsg = e.message ?: "操作失败"
                            }
                        }
                    },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentCrimsonDark)
                ) {
                    Icon(Icons.Rounded.Lightbulb, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("全屋关灯", fontSize = 12.sp)
                }
            }
        }

        if (statusMsg.isNotBlank()) {
            Text(statusMsg, color = AccentCrimson, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 4.dp))
        }

        val rooms = state?.rooms.orEmpty()
        if (loading && rooms.isEmpty()) {
            Text("正在读取米家设备…", color = TextMuted, fontSize = 13.sp)
        } else if (rooms.isEmpty()) {
            PastelStripedCard(baseColor = CardSurface, stripeColor = CardSurfaceAlt) {
                Text(
                    "暂时没有房间配置。请确认服务端 config.json 已开启 Home Assistant。",
                    color = TextMuted,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(18.dp)
                )
            }
        } else {
            rooms.forEachIndexed { idx, room ->
                val (bg, stripe) = when (idx % 3) {
                    0 -> PastelMistBlue to PastelMistBlueStripe
                    1 -> PastelLavender to PastelLavenderStripe
                    else -> PastelRose to PastelRoseStripe
                }
                PastelStripedCard(baseColor = bg, stripeColor = stripe) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(room.name, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        (room.lights + room.switches).forEach { dev ->
                            DeviceRow(
                                device = dev,
                                onToggle = { turnOn ->
                                    scope.launch {
                                        try {
                                            api.toggleSmartHomeDevice(dev.entityId, turnOn)
                                            statusMsg = "已发送：${dev.name} ${if (turnOn) "开启" else "关闭"}"
                                            load()
                                        } catch (e: Exception) {
                                            statusMsg = if (e.message?.contains("guard_denied") == true) {
                                                "${dev.name} 受安全门禁保护（默认只读）"
                                            } else e.message ?: "控制失败"
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }

        Text(
            "注：标有「离线」的灯通常是墙面物理开关断电了；开关类家电默认只读防误触。",
            color = TextMuted,
            fontSize = 11.sp,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }
}

@Composable
private fun DeviceRow(device: SmartHomeDevice, onToggle: (Boolean) -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color.White.copy(alpha = 0.72f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (device.isLight) Icons.Rounded.Lightbulb else Icons.Rounded.PowerSettingsNew,
                contentDescription = null,
                tint = if (!device.available) TextMuted else if (device.isOn) AccentAmber else TextPrimary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(device.name, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text(
                    text = when {
                        !device.available -> "离线（检查物理开关是否通电）"
                        device.isOn -> "开启中"
                        else -> "已关闭"
                    },
                    color = if (!device.available) TextMuted else if (device.isOn) StatusOk else TextMuted,
                    fontSize = 11.sp
                )
            }
            if (device.isLight) {
                Switch(
                    checked = device.isOn,
                    onCheckedChange = onToggle,
                    enabled = device.available,
                    colors = SwitchDefaults.colors(checkedTrackColor = AccentCrimson)
                )
            } else {
                Surface(shape = RoundedCornerShape(999.dp), color = CardSurfaceAlt) {
                    Text(
                        text = if (device.isOn) "运行中" else "待机 · 只读",
                        color = TextMuted,
                        fontSize = 10.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}
