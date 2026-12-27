package com.dreamlanding.android.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dreamlanding.android.R
import com.dreamlanding.android.data.ConfigStore
import com.dreamlanding.android.data.DreamApiClient
import com.dreamlanding.android.data.ParcelItem
import com.dreamlanding.android.services.SmsInboxScanner
import com.dreamlanding.android.ui.components.AnimatedGifSticker
import com.dreamlanding.android.ui.theme.*
import com.dreamlanding.android.widget.DreamWidgetProvider
import kotlinx.coroutines.launch
import java.time.LocalDate

@Composable
fun ParcelsScreen(config: ConfigStore, api: DreamApiClient) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<ParcelItem>>(emptyList()) }
    var smsInput by remember { mutableStateOf("") }
    var showAdd by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf("") }
    var onDutyAgent by remember {
        mutableStateOf(if (LocalDate.now().dayOfMonth % 2 == 1) "sylus" else "caleb")
    }
    val isCaleb = onDutyAgent == "caleb"
    val parcelGifRes = if (isCaleb) R.raw.chibi_caleb_parcel else R.raw.chibi_parcel
    val parcelFallbackRes = if (isCaleb) R.drawable.chibi_caleb_parcel else R.drawable.chibi_parcel

    fun load() {
        if (!config.isConfigured()) return
        scope.launch {
            try {
                items = api.fetchParcels()
                val sum = api.fetchSummary()
                sum.duty?.onDuty?.takeIf { it.isNotBlank() }?.let { onDutyAgent = it }
                DreamWidgetProvider.refreshAll(context)
            } catch (e: Exception) {
                statusMsg = e.message ?: "加载失败"
            }
        }
    }

    fun scanInbox(showIfEmpty: Boolean) {
        if (!config.isConfigured() || scanning) return
        scope.launch {
            scanning = true
            try {
                val res = SmsInboxScanner.scanRecentInbox(context, config, api, hoursBack = 72L)
                if (res.created > 0 || showIfEmpty) {
                    statusMsg = res.message
                }
                items = api.fetchParcels()
                api.fetchSummary()
                DreamWidgetProvider.refreshAll(context)
            } catch (e: Exception) {
                if (showIfEmpty) statusMsg = e.message ?: "扫描失败"
            } finally {
                scanning = false
            }
        }
    }

    LaunchedEffect(Unit) {
        load()
        if (config.smsAutoCapture && SmsInboxScanner.hasReadSmsPermission(context)) {
            scanInbox(showIfEmpty = false)
        }
    }

    val pendingCount = items.count { it.status != "picked" && it.status != "done" }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgObsidian)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("取件码", color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text("自动监听短信与通知栏 · 可粘贴识别", color = TextMuted, fontSize = 12.sp)
            }
            Surface(
                onClick = { scanInbox(showIfEmpty = true) },
                shape = RoundedCornerShape(999.dp),
                color = CardSurface,
                modifier = Modifier.height(38.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Rounded.MarkEmailRead, contentDescription = "扫描短信", tint = AccentCrimson, modifier = Modifier.size(16.dp))
                    Text(if (scanning) "扫描中…" else "扫短信", color = AccentCrimson, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
            Spacer(Modifier.width(8.dp))
            Surface(onClick = { showAdd = !showAdd }, shape = CircleShape, color = CardSurface, modifier = Modifier.size(38.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Add, contentDescription = "粘贴识别", tint = AccentCrimson, modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.width(8.dp))
            Surface(onClick = { load() }, shape = CircleShape, color = CardSurface, modifier = Modifier.size(38.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = TextPrimary, modifier = Modifier.size(20.dp))
                }
            }
        }

        // Cute banner with on-duty companion parcel animation!
        PastelStripedCard(baseColor = PastelWarmGold, stripeColor = PastelWarmGoldStripe) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = if (pendingCount > 0) "还有 $pendingCount 件待取" else "全部已取走",
                        color = TextPrimary,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (isCaleb) {
                            "哥哥帮你盯着菜鸟、淘宝、拼多多、微信里的取件码，别落下了。"
                        } else {
                            "梅菲斯特会帮你把菜鸟、淘宝、拼多多、微信里的取件码叼回来。"
                        },
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                }
                AnimatedGifSticker(
                    gifResId = parcelGifRes,
                    fallbackDrawableId = parcelFallbackRes,
                    contentDescription = if (isCaleb) "夏以昼接快递动图" else "梅菲斯特叼快递动图",
                    modifier = Modifier.size(108.dp)
                )
            }
        }

        if (showAdd) {
            PastelStripedCard(baseColor = CardSurface, stripeColor = CardSurfaceAlt) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = smsInput,
                        onValueChange = { smsInput = it },
                        label = { Text("粘贴取件短信/通知文本") },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 4
                    )
                    Button(
                        onClick = {
                            if (smsInput.isBlank()) return@Button
                            scope.launch {
                                try {
                                    val res = api.ingestSmsText(smsInput, "manual_paste")
                                    val matched = res.optInt("matched", 0)
                                    statusMsg = if (matched > 0) "已识别并添加 $matched 条包裹" else "没认出取件码，请检查文本"
                                    smsInput = ""
                                    showAdd = false
                                    load()
                                } catch (e: Exception) {
                                    statusMsg = e.message ?: "识别失败"
                                }
                            }
                        },
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCrimsonDark)
                    ) {
                        Text("自动识别并入库")
                    }
                }
            }
        }

        if (statusMsg.isNotBlank()) {
            Text(statusMsg, color = AccentCrimson, fontSize = 12.sp)
        }

        if (items.isEmpty()) {
            PastelStripedCard(baseColor = CardSurface, stripeColor = CardSurfaceAlt) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AnimatedGifSticker(
                        gifResId = parcelGifRes,
                        fallbackDrawableId = parcelFallbackRes,
                        contentDescription = if (isCaleb) "夏以昼接快递动图" else "梅菲斯特叼快递动图",
                        modifier = Modifier.size(124.dp)
                    )
                    Text(
                        if (isCaleb) "没有待取快递啦，哥哥都替你收好了" else "没有待取快递啦，已经替你收好了",
                        color = TextMuted,
                        fontSize = 13.sp
                    )
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(items, key = { it.id }) { p ->
                    val isDone = p.status == "picked" || p.status == "done"
                    PastelStripedCard(
                        baseColor = if (isDone) CardSurface else PastelWarmGold,
                        stripeColor = if (isDone) CardSurfaceAlt else PastelWarmGoldStripe
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = p.pickupCode,
                                    color = if (isDone) TextMuted else AccentCrimson,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = listOf(p.stationName, p.courier).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "快递驿站" },
                                    color = TextPrimary,
                                    fontSize = 13.sp
                                )
                                Text(
                                    text = if (isDone) "已取件" else "待取 · ${p.source}",
                                    color = if (isDone) StatusOk else TextMuted,
                                    fontSize = 11.sp
                                )
                            }
                            IconButton(onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("pickup_code", p.pickupCode))
                                Toast.makeText(context, "已复制 ${p.pickupCode}", Toast.LENGTH_SHORT).show()
                            }) { Icon(Icons.Rounded.ContentCopy, contentDescription = "复制", tint = TextMuted) }
                            if (!isDone) {
                                IconButton(onClick = {
                                    scope.launch {
                                        try {
                                            api.updateParcelStatus(p.id, "picked")
                                            load()
                                        } catch (e: Exception) {
                                            statusMsg = e.message ?: "更新失败"
                                        }
                                    }
                                }) { Icon(Icons.Rounded.CheckCircle, contentDescription = "标为已取", tint = StatusOk) }
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    try {
                                        api.deleteParcel(p.id)
                                        load()
                                    } catch (e: Exception) {
                                        statusMsg = e.message ?: "删除失败"
                                    }
                                }
                            }) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "删除", tint = TextMuted) }
                        }
                    }
                }
            }
        }
    }
}
