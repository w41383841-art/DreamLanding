package com.dreamlanding.android.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import com.dreamlanding.android.R
import com.dreamlanding.android.data.ConfigStore
import com.dreamlanding.android.data.DreamApiClient
import com.dreamlanding.android.data.SummaryState
import com.dreamlanding.android.services.DeviceTelemetry
import com.dreamlanding.android.services.HealthConnectReader
import com.dreamlanding.android.services.NoteNotifier
import com.dreamlanding.android.ui.components.AnimatedGifSticker
import com.dreamlanding.android.ui.theme.*
import com.dreamlanding.android.widget.DreamWidgetProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Composable
fun HomeScreen(
    config: ConfigStore,
    api: DreamApiClient,
    onGoSettings: () -> Unit,
    onGoParcels: () -> Unit,
    onGoTodos: () -> Unit,
    onGoLife: () -> Unit,
    onGoSmartHome: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var summary by remember { mutableStateOf<SummaryState?>(null) }
    var statusMsg by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(false) }
    var pokeScale by remember { mutableStateOf(1f) }
    var pokeIndex by remember { mutableIntStateOf(0) }
    var pokeBubble by remember { mutableStateOf("") }

    val pokeLines = remember {
        listOf(
            "嗯，在呢，别戳了。",
            "今晚早点睡，听话。",
            "累了就过来靠着。",
            "梅菲斯特盯着你快递呢。"
        )
    }

    val animatedPoke by animateFloatAsState(
        targetValue = pokeScale,
        animationSpec = spring(dampingRatio = 0.42f, stiffness = Spring.StiffnessMediumLow),
        label = "poke"
    )

    fun refresh(reportToo: Boolean = false) {
        if (!config.isConfigured()) {
            statusMsg = "先去设置里填服务端地址和 Token 吧"
            return
        }
        scope.launch {
            loading = true
            try {
                if (reportToo) {
                    val bat = DeviceTelemetry.getBatteryPercent(context)
                    val place = DeviceTelemetry.resolveCurrentPlace(context, config)
                    val health = HealthConnectReader.readLatest(context)
                    api.reportState(
                        placeName = place.placeName,
                        isHome = place.isHome,
                        batteryPercent = bat,
                        latApprox = place.latApprox,
                        lonApprox = place.lonApprox,
                        steps = health.steps,
                        heartRate = health.heartRate,
                        sleepHours = health.sleepHours,
                        triggerReason = "manual_refresh"
                    )
                }
                summary = api.fetchSummary()
                NoteNotifier.checkAndNotify(context, config, summary?.note)
                DreamWidgetProvider.refreshAll(context)
                statusMsg = if (reportToo) "已同步状态" else ""
            } catch (e: Exception) {
                statusMsg = e.message ?: "连接失败"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        if (config.isConfigured()) refresh(false)
    }

    val (chibiGifRes, chibiFallbackRes) = when {
        summary?.sleepStatus?.state == "asleep" || summary?.sleepStatus?.state == "probably_asleep" ->
            R.raw.chibi_nap to R.drawable.chibi_nap
        summary?.chibiPose == "busy" ->
            R.raw.chibi_busy to R.drawable.chibi_busy
        summary?.chibiPose == "parcel" ->
            R.raw.chibi_parcel to R.drawable.chibi_parcel
        else ->
            R.raw.chibi_waiting to R.drawable.chibi_waiting
    }

    val heroTitle = when {
        summary?.sleepStatus?.state == "asleep" -> "陪你安静睡会儿"
        summary?.chibiPose == "busy" -> "在看点东西，随时叫我"
        (summary?.pendingParcelsCount ?: 0) > 0 -> "有 ${summary?.pendingParcelsCount} 件快递等你拿"
        else -> "坐好乖乖等你回来"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgObsidian)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("梦境登陆", color = TextPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text("Hi ${config.userName} · ${config.companionName}在线", color = TextMuted, fontSize = 13.sp)
            }
            Surface(
                onClick = { refresh(false) },
                shape = CircleShape,
                color = CardSurface,
                border = androidx.compose.foundation.BorderStroke(1.dp, DividerSubtle),
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = TextPrimary, modifier = Modifier.size(20.dp))
                }
            }
        }

        if (!config.isConfigured()) {
            PastelStripedCard(
                baseColor = PastelWarmGold,
                stripeColor = PastelWarmGoldStripe,
                cornerRadius = 16.dp,
                onClick = onGoSettings
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Link, contentDescription = null, tint = AccentAmber, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("请先在「设置」页填入服务端地址与 Token", color = TextPrimary, fontSize = 13.sp)
                }
            }
        }

        // Hero Companion Card
        PastelStripedCard(
            baseColor = PastelMistBlue,
            stripeColor = PastelMistBlueStripe,
            borderColor = Color(0x206E8090),
            cornerRadius = 24.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 12.dp, top = 16.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1.05f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(shape = RoundedCornerShape(999.dp), color = Color.White.copy(alpha = 0.78f)) {
                            Text(
                                text = "✦ ${config.companionName} · 今日状态",
                                color = AccentCrimson,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        Text(heroTitle, color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, lineHeight = 26.sp)
                        val quickPlace = summary?.placeName?.ifBlank { config.defaultPlaceName } ?: config.defaultPlaceName
                        val quickWeather = summary?.weather?.summaryLine.orEmpty()
                        Text(
                            text = if (quickWeather.isNotBlank()) "位置：$quickPlace · $quickWeather" else "位置：$quickPlace",
                            color = TextMuted,
                            fontSize = 11.sp,
                            maxLines = 2
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { showDetails = !showDetails }
                        ) {
                            Text(
                                text = if (showDetails) "收起详情" else "展开详情",
                                color = AccentCrimson,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Icon(
                                imageVector = if (showDetails) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                contentDescription = null,
                                tint = AccentCrimson,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Button(
                            onClick = { refresh(true) },
                            enabled = !loading,
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AccentCrimsonDark),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)
                        ) {
                            Text(if (loading) "同步中…" else "同步状态", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .weight(0.95f)
                            .height(162.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                pokeIndex = (pokeIndex + 1) % pokeLines.size
                                pokeBubble = pokeLines[pokeIndex]
                                scope.launch {
                                    pokeScale = 1.18f
                                    delay(140)
                                    pokeScale = 0.94f
                                    delay(120)
                                    pokeScale = 1f
                                    delay(2200)
                                    pokeBubble = ""
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedGifSticker(
                            gifResId = chibiGifRes,
                            fallbackDrawableId = chibiFallbackRes,
                            contentDescription = "Q版秦彻动图",
                            modifier = Modifier
                                .fillMaxSize()
                                .scale(animatedPoke)
                        )
                        if (pokeBubble.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color.White.copy(alpha = 0.95f),
                                shadowElevation = 2.dp,
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 2.dp)
                            ) {
                                Text(
                                    text = pokeBubble,
                                    color = AccentCrimson,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                AnimatedVisibility(visible = showDetails) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color.White.copy(alpha = 0.78f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            val s = summary
                            DetailBullet("位置：${s?.placeName?.ifBlank { config.defaultPlaceName } ?: config.defaultPlaceName}")
                            DetailBullet("电量：${s?.batteryPercent?.let { "${it}%" } ?: "未上报"}")
                            DetailBullet("今日步数：${s?.steps?.toString() ?: "待接入"}")
                            DetailBullet("最近心率：${s?.heartRate?.let { "${it} bpm" } ?: "待接入"}")
                            DetailBullet("睡眠状态：${s?.sleepStatus?.displayLabel() ?: config.cachedSleepLabel}${s?.sleepHours?.let { "（昨晚 ${it} 小时）" } ?: ""}")
                            DetailBullet("最近生理期：${s?.latestPeriodDate?.ifBlank { "未记录" } ?: "未记录"}")
                            DetailBullet("待取快递：${s?.pendingParcelsCount ?: config.cachedParcelsCount} 件")
                            DetailBullet("待办事项：${s?.pendingTodosCount ?: config.cachedTodosCount} 条")
                            DetailBullet("今日排班：${s?.todayShift?.ifBlank { "未填写" } ?: "未填写"}")
                            DetailBullet("明日排班：${s?.tomorrowShift?.ifBlank { "未填写" } ?: "未填写"}")
                            DetailBullet("天气：${s?.weather?.summaryLine?.ifBlank { "未获取" } ?: "未获取"}")
                            DetailBullet("家里：${s?.homeLine?.ifBlank { "未同步" } ?: "未同步"}")
                        }
                    }
                }
            }
        }

        // Wide sticky note card
        PastelStripedCard(
            baseColor = CardSurface,
            stripeColor = PastelRoseStripe.copy(alpha = 0.35f),
            borderColor = AccentCrimson.copy(alpha = 0.22f),
            cornerRadius = 22.dp
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.MailOutline, contentDescription = null, tint = AccentCrimson, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("来自${config.companionName}的小纸条", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(summary?.note?.updatedAt?.take(16)?.replace("T", " ").orEmpty(), color = TextMuted, fontSize = 10.sp)
                }
                Text(
                    text = summary?.note?.message ?: config.cachedNote,
                    color = TextPrimary,
                    fontSize = 15.sp,
                    lineHeight = 22.sp
                )
            }
        }

        // 2x2 Sketchbook Grid
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val placeText = summary?.placeName?.ifBlank { config.defaultPlaceName } ?: config.defaultPlaceName
            val weatherSub = summary?.weather?.summaryLine?.ifBlank { "点此上报位置与天气" } ?: "点此上报位置与天气"
            SketchGridCard(
                modifier = Modifier.weight(1f),
                baseColor = PastelLavender,
                stripeColor = PastelLavenderStripe,
                icon = Icons.Rounded.LocationOn,
                badge = "感知",
                title = placeText,
                subtitle = weatherSub,
                onClick = { refresh(true) }
            )
            val parcelCount = summary?.pendingParcelsCount ?: config.cachedParcelsCount
            SketchGridCard(
                modifier = Modifier.weight(1f),
                baseColor = PastelWarmGold,
                stripeColor = PastelWarmGoldStripe,
                icon = Icons.Rounded.Inventory2,
                badge = if (parcelCount > 0) "待取 $parcelCount" else "已清空",
                title = if (parcelCount > 0) "$parcelCount 件待取件" else "暂无待取件",
                subtitle = "点这里 → 取件码",
                onClick = onGoParcels
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val todoCount = summary?.pendingTodosCount ?: config.cachedTodosCount
            SketchGridCard(
                modifier = Modifier.weight(1f),
                baseColor = PastelRose,
                stripeColor = PastelRoseStripe,
                icon = Icons.Rounded.Checklist,
                badge = if (todoCount > 0) "$todoCount 条" else "空空的",
                title = "小待办",
                subtitle = "点进来记一记、勾一勾",
                onClick = onGoTodos
            )
            val latestPeriodDate = summary?.latestPeriodDate.orEmpty()
            val predictedStr = summary?.predictedNextPeriod.orEmpty()
            val nextDate = try {
                if (predictedStr.length >= 10) LocalDate.parse(predictedStr.take(10))
                else if (latestPeriodDate.length >= 10) LocalDate.parse(latestPeriodDate.take(10)).plusDays(config.defaultCycleDays.toLong())
                else null
            } catch (_: Exception) { null }
            val startParsed = try {
                if (latestPeriodDate.length >= 10) LocalDate.parse(latestPeriodDate.take(10)) else null
            } catch (_: Exception) { null }
            val todayLd = LocalDate.now()
            val dFromStart = startParsed?.let { ChronoUnit.DAYS.between(it, todayLd).toInt() }
            val dToNext = nextDate?.let { ChronoUnit.DAYS.between(todayLd, it).toInt() }
            val pBadge = when {
                dFromStart != null && dFromStart in 0 until config.defaultPeriodDays -> "第 ${dFromStart + 1} 天"
                dToNext != null && dToNext > 0 -> "剩 $dToNext 天"
                dToNext == 0 -> "预计今天"
                dToNext != null && dToNext < 0 -> "推迟 ${-dToNext} 天"
                else -> "未记录"
            }
            val pTitle = when {
                dFromStart != null && dFromStart in 0 until config.defaultPeriodDays -> "经期第 ${dFromStart + 1} 天"
                dToNext != null && dToNext > 0 -> "距下次 $dToNext 天"
                dToNext == 0 -> "预计今天开始"
                else -> "生理期"
            }
            SketchGridCard(
                modifier = Modifier.weight(1f),
                baseColor = PastelRose,
                stripeColor = PastelRoseStripe,
                icon = Icons.Rounded.Favorite,
                badge = pBadge,
                title = pTitle,
                subtitle = if (nextDate != null) "预计 ${nextDate.toString().substring(5)}" else "点进来记一下",
                onClick = onGoLife
            )
        }

        // Dedicated Health & Sleep Strip
        PastelStripedCard(
            baseColor = PastelMistBlue,
            stripeColor = PastelMistBlueStripe,
            cornerRadius = 18.dp,
            onClick = onGoLife
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(shape = CircleShape, color = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(32.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Bedtime, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(17.dp))
                    }
                }
                val stepsTxt = summary?.steps?.let { "$it 步" } ?: "步数待同步"
                val hrTxt = summary?.heartRate?.let { "$it bpm" } ?: "心率待同步"
                val slpTxt = summary?.sleepHours?.let { "睡眠 ${it}h" } ?: (summary?.sleepStatus?.displayLabel() ?: config.cachedSleepLabel)
                Column(modifier = Modifier.weight(1f)) {
                    Text("健康 · 睡眠", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text("$stepsTxt · $hrTxt · $slpTxt", color = TextMuted, fontSize = 12.sp)
                }
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = TextMuted, modifier = Modifier.size(18.dp))
            }
        }

        // SmartHome Card
        PastelStripedCard(
            baseColor = PastelWarmGold,
            stripeColor = PastelWarmGoldStripe,
            cornerRadius = 22.dp,
            onClick = onGoSmartHome
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(shape = CircleShape, color = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(34.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Home, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(18.dp))
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("小窝家居", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text("可选接入 Home Assistant", color = TextMuted, fontSize = 11.sp)
                    }
                }
                Text(
                    text = summary?.homeLine?.ifBlank { "点进来查看或配置你的智能家居。" }
                        ?: "点进来查看或配置你的智能家居。",
                    color = TextMuted,
                    fontSize = 12.sp
                )
            }
        }

        if (statusMsg.isNotBlank()) {
            Text(statusMsg, color = AccentCrimson, fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun DetailBullet(text: String) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("•", color = AccentAmber, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(text, color = TextPrimary, fontSize = 12.sp, lineHeight = 17.sp)
    }
}

@Composable
private fun SketchGridCard(
    modifier: Modifier = Modifier,
    baseColor: Color,
    stripeColor: Color,
    icon: ImageVector,
    badge: String,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    PastelStripedCard(
        modifier = modifier,
        baseColor = baseColor,
        stripeColor = stripeColor,
        cornerRadius = 22.dp,
        onClick = onClick
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 124.dp)
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = CircleShape, color = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(34.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(icon, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(18.dp))
                    }
                }
                Spacer(Modifier.weight(1f))
                Surface(shape = RoundedCornerShape(999.dp), color = Color.White.copy(alpha = 0.85f)) {
                    Text(badge, color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp))
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(subtitle, color = TextMuted, fontSize = 11.sp, maxLines = 1)
            }
        }
    }
}
