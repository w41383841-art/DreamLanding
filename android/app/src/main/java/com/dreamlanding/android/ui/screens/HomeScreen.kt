package com.dreamlanding.android.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dreamlanding.android.R
import com.dreamlanding.android.data.ConfigStore
import com.dreamlanding.android.data.DreamApiClient
import com.dreamlanding.android.data.HeartRateSample
import com.dreamlanding.android.data.MailboxNote
import com.dreamlanding.android.data.ManualPlaceMode
import com.dreamlanding.android.data.MiHealth
import com.dreamlanding.android.data.SummaryState
import com.dreamlanding.android.services.DeviceTelemetry
import com.dreamlanding.android.services.HealthConnectReader
import com.dreamlanding.android.services.NoteNotifier
import com.dreamlanding.android.services.SmsInboxScanner
import com.dreamlanding.android.ui.components.AnimatedGifSticker
import com.dreamlanding.android.ui.theme.*
import com.dreamlanding.android.widget.DreamWidgetProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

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
    var summary by remember { mutableStateOf(api.loadCachedSummary()) }
    var manualPlaceMode by remember { mutableStateOf(config.manualPlaceMode) }
    var statusMsg by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(false) }
    var showMailbox by remember { mutableStateOf(false) }
    var mailboxItems by remember { mutableStateOf<List<MailboxNote>>(emptyList()) }
    var mailboxUnread by remember { mutableIntStateOf(0) }
    var localDutyOverride by remember { mutableStateOf<String?>(null) }
    var pokeScale by remember { mutableStateOf(1f) }
    var pokeRotate by remember { mutableStateOf(0f) }
    var pokeIndex by remember { mutableIntStateOf(0) }
    var pokeBubble by remember { mutableStateOf("") }

    val onDutyAgent = "sylus"
    val isDutyOverride = false
    val palette = paletteForAgent("sylus")
    val isCaleb = false

    val pokeLines = remember {
        listOf(
            "嗯，在呢，别戳了。",
            "今晚早点睡，听话。",
            "累了就过来靠着。",
            "梅菲斯特盯着你快递呢。"
        )
    }

    // Soft breathing idle animation for Q-version Qin Che
    val infiniteTransition = rememberInfiniteTransition(label = "chibi_breathe")
    val breatheOffset by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = -8f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breathe_y"
    )

    val animatedPoke by animateFloatAsState(
        targetValue = pokeScale,
        animationSpec = spring(dampingRatio = 0.42f, stiffness = Spring.StiffnessMediumLow),
        label = "poke"
    )

    val animatedRotate by animateFloatAsState(
        targetValue = pokeRotate,
        animationSpec = spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium),
        label = "poke_rot"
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
                    val resolvedPlace = DeviceTelemetry.resolveCurrentPlace(context, config)
                    val health = HealthConnectReader.readLatest(context)
                    api.reportState(
                        placeName = resolvedPlace.placeName,
                        isHome = resolvedPlace.isHome,
                        batteryPercent = bat,
                        latApprox = resolvedPlace.latApprox,
                        lonApprox = resolvedPlace.lonApprox,
                        steps = health.steps,
                        heartRate = health.heartRate,
                        sleepHours = health.sleepHours,
                        triggerReason = "manual_refresh"
                    )
                    config.lastReportAtMs = System.currentTimeMillis()
                    if (config.smsAutoCapture && SmsInboxScanner.hasReadSmsPermission(context)) {
                        SmsInboxScanner.scanRecentInbox(context, config, api, hoursBack = 72L)
                    }
                }
                summary = api.fetchSummary()
                NoteNotifier.checkAndNotify(context, config, summary?.note, summary?.duty?.onDuty)
                mailboxUnread = summary?.mailboxUnreadCount ?: 0
                if (summary?.mailboxPreview?.isNotEmpty() == true && mailboxItems.isEmpty()) {
                    mailboxItems = summary?.mailboxPreview.orEmpty()
                }
                localDutyOverride = null
                DreamWidgetProvider.refreshAll(context)
                statusMsg = if (reportToo) "已同步状态" else ""
            } catch (e: Exception) {
                statusMsg = e.message ?: "连接失败"
            } finally {
                loading = false
            }
        }
    }

    fun switchDuty(targetAgent: String) {
        // Single-character Qin Che edition: no-op
    }

    fun toggleMailbox() {
        val opening = !showMailbox
        showMailbox = opening
        if (opening && config.isConfigured()) {
            scope.launch {
                try {
                    mailboxItems = api.fetchMailbox()
                    if (mailboxUnread > 0) {
                        mailboxUnread = api.markMailboxRead(null)
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        if (config.isConfigured()) {
            val stale = System.currentTimeMillis() - config.lastReportAtMs > 10 * 60_000L
            refresh(reportToo = stale)
            // Foreground slow-tier sync (15s while HomeScreen is visible; auto-cancels on background,
            // where NotePollService continues low-frequency background polling seamlessly).
            while (true) {
                delay(15_000L)
                if (!loading && config.isConfigured()) {
                    try {
                        val fresh = api.fetchSummary()
                        summary = fresh
                        NoteNotifier.checkAndNotify(context, config, fresh.note, fresh.duty?.onDuty)
                        mailboxUnread = fresh.mailboxUnreadCount
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    // Pick sticker by live pose/sleep state (Qin Che full 5-state set + vinyl cozy)
    val (chibiGifRes, chibiFallbackRes) = when {
        summary?.sleepStatus?.state == "asleep" || summary?.sleepStatus?.state == "probably_asleep" ->
            R.raw.chibi_nap to R.drawable.chibi_nap
        summary?.chibiPose == "busy" ->
            R.raw.chibi_busy to R.drawable.chibi_busy
        summary?.chibiPose == "parcel" ->
            R.raw.chibi_parcel to R.drawable.chibi_parcel
        summary?.chibiPose == "snack" ->
            0 to R.drawable.chibi_snack
        summary?.chibiPose == "cozy_home" ->
            0 to R.drawable.chibi_vinyl
        else ->
            R.raw.chibi_waiting to R.drawable.chibi_waiting
    }

    val heroTitle = when {
        isCaleb && summary?.sleepStatus?.state == "asleep" -> "给你盖好被子，安心睡"
        isCaleb && summary?.chibiPose == "busy" -> "在摆弄飞机模型呢"
        isCaleb && (summary?.pendingParcelsCount ?: 0) > 0 -> "有 ${summary?.pendingParcelsCount} 件快递等你拿"
        isCaleb -> "坐着等你回家吃苹果"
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
        // Top Header (matches DreamLanding sketchbook aesthetic)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "归处",
                    color = TextPrimary,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Hi ${config.userName} · ${palette.displayName}在线",
                    color = TextMuted,
                    fontSize = 13.sp
                )
            }
            Surface(
                onClick = { refresh(true) },
                shape = CircleShape,
                color = CardSurface,
                tonalElevation = 1.dp,
                border = androidx.compose.foundation.BorderStroke(1.dp, DividerSubtle),
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = TextPrimary, modifier = Modifier.size(20.dp))
                }
            }
        }

        // Compact manual place chips ("在家" / "单位", mutually exclusive; both off = auto GPS)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val isHomeFixed = manualPlaceMode == ManualPlaceMode.HOME
            val isWorkFixed = manualPlaceMode == ManualPlaceMode.WORK

            Surface(
                onClick = {
                    val next = if (isHomeFixed) ManualPlaceMode.AUTO else ManualPlaceMode.HOME
                    config.manualPlaceMode = next
                    manualPlaceMode = next
                    refresh(reportToo = true)
                },
                shape = RoundedCornerShape(999.dp),
                color = if (isHomeFixed) palette.accentDark else CardSurface,
                border = if (isHomeFixed) null else androidx.compose.foundation.BorderStroke(1.dp, DividerSubtle)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Home,
                        contentDescription = "在家",
                        tint = if (isHomeFixed) Color.White else TextMuted,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = if (isHomeFixed) "已固定在家" else "在家",
                        color = if (isHomeFixed) Color.White else TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = if (isHomeFixed) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }

            Surface(
                onClick = {
                    val next = if (isWorkFixed) ManualPlaceMode.AUTO else ManualPlaceMode.WORK
                    config.manualPlaceMode = next
                    manualPlaceMode = next
                    refresh(reportToo = true)
                },
                shape = RoundedCornerShape(999.dp),
                color = if (isWorkFixed) palette.accentDark else CardSurface,
                border = if (isWorkFixed) null else androidx.compose.foundation.BorderStroke(1.dp, DividerSubtle)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Work,
                        contentDescription = "单位",
                        tint = if (isWorkFixed) Color.White else TextMuted,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = if (isWorkFixed) "已固定在${config.workPlaceName}" else config.workPlaceName,
                        color = if (isWorkFixed) Color.White else TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = if (isWorkFixed) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }

            Spacer(Modifier.weight(1f))
            Text(
                text = when (manualPlaceMode) {
                    ManualPlaceMode.AUTO -> "自动定位"
                    ManualPlaceMode.HOME -> "省电锁定"
                    ManualPlaceMode.WORK -> "省电锁定"
                },
                color = TextMuted,
                fontSize = 11.sp
            )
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
                    Text("请先在「设置」页填入 Mac 服务端地址与 Token", color = TextPrimary, fontSize = 13.sp)
                }
            }
        }

        // Hero Companion Card with breathing Q-version sticker + expandable details
        PastelStripedCard(
            baseColor = palette.heroBase,
            stripeColor = palette.heroStripe,
            borderColor = palette.heroBorder,
            cornerRadius = 24.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 12.dp, top = 16.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1.05f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color.White.copy(alpha = 0.82f)
                        ) {
                            Text(
                                text = "✦ ${palette.displayName} · 今日当班",
                                color = palette.accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        Text(
                            text = heroTitle,
                            color = TextPrimary,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 26.sp
                        )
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
                                color = palette.accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Icon(
                                imageVector = if (showDetails) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Button(
                            onClick = { refresh(true) },
                            enabled = !loading,
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = palette.accentDark),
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
                                    pokeScale = 1.20f
                                    pokeRotate = -8f
                                    delay(130)
                                    pokeRotate = 8f
                                    pokeScale = 0.94f
                                    delay(130)
                                    pokeRotate = 0f
                                    pokeScale = 1f
                                    delay(2200)
                                    pokeBubble = ""
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (chibiGifRes != 0) {
                            AnimatedGifSticker(
                                gifResId = chibiGifRes,
                                fallbackDrawableId = chibiFallbackRes,
                                contentDescription = "Q版${palette.displayName}动图",
                                modifier = Modifier
                                    .fillMaxSize()
                                    .scale(animatedPoke)
                            )
                        } else {
                            Image(
                                painter = painterResource(id = chibiFallbackRes),
                                contentDescription = "Q版${palette.displayName}",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .offset(y = breatheOffset.dp)
                                    .rotate(animatedRotate)
                                    .scale(animatedPoke)
                            )
                        }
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
                                    color = palette.accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                // Expandable all-in-one details panel (like 梦梦's dropdown!)
                AnimatedVisibility(visible = showDetails) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color.White.copy(alpha = 0.78f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            val s = summary
                            val batText = s?.batteryPercent?.let { "${it}%" } ?: "未上报"
                            DetailBullet("位置：${s?.placeName?.ifBlank { config.defaultPlaceName } ?: config.defaultPlaceName}")
                            DetailBullet("电量：$batText")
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
                            val syncHm = formatLocalIsoHm(s?.updatedAt)
                            if (syncHm.isNotBlank()) {
                                DetailBullet("上次同步：$syncHm")
                            }
                        }
                    }
                }
            }
        }

        // Wide On-Duty Sticky Note Banner (right below Hero, above 2x2 grid) + Folded Mailbox
        val offDutyPalette = paletteForAgent("sylus")
        val noteText = summary?.note?.message?.takeIf { it.isNotBlank() }
            ?: if (isCaleb) "今天轮到哥哥当班，还没塞新纸条，先好好吃饭。" else config.cachedNote
        val noteTime = formatLocalIsoHm(summary?.note?.updatedAt)
        PastelStripedCard(
            baseColor = palette.noteBase,
            stripeColor = palette.noteStripe,
            borderColor = palette.accent.copy(alpha = 0.22f),
            cornerRadius = 22.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = palette.accent.copy(alpha = 0.14f),
                        modifier = Modifier.size(26.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.MailOutline,
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "来自${palette.displayName}的小纸条",
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    if (noteTime.isNotBlank()) {
                        Text(text = noteTime, color = TextMuted, fontSize = 10.sp)
                    }
                }
                Text(
                    text = noteText,
                    color = TextPrimary,
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = { toggleMailbox() },
                        shape = RoundedCornerShape(999.dp),
                        color = Color.White.copy(alpha = 0.85f),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            if (mailboxUnread > 0) offDutyPalette.accent.copy(alpha = 0.55f) else DividerSubtle
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            if (mailboxUnread > 0) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .background(offDutyPalette.accent, CircleShape)
                                )
                            }
                            Text(
                                text = if (showMailbox) "收起折角信箱" else if (mailboxUnread > 0) "折角信箱 · $mailboxUnread" else "折角信箱",
                                color = if (mailboxUnread > 0) offDutyPalette.accent else TextMuted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Icon(
                                imageVector = if (showMailbox) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = if (mailboxUnread > 0) offDutyPalette.accent else TextMuted,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
                AnimatedVisibility(visible = showMailbox) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color.White.copy(alpha = 0.80f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (mailboxItems.isEmpty()) {
                                Text(
                                    text = "折角信箱还是空的，非当班那天来的纸条会安静收在这里。",
                                    color = TextMuted,
                                    fontSize = 12.sp
                                )
                            } else {
                                mailboxItems.take(6).forEach { m ->
                                    val mp = paletteForAgent(m.agentId)
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = mp.displayName,
                                                color = mp.accent,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Text(
                                                text = formatLocalIsoHm(m.createdAt),
                                                color = TextMuted,
                                                fontSize = 10.sp
                                            )
                                        }
                                        Text(
                                            text = m.message,
                                            color = TextPrimary,
                                            fontSize = 13.sp,
                                            lineHeight = 19.sp
                                        )
                                    }
                                    HorizontalDivider(color = DividerSubtle.copy(alpha = 0.6f))
                                }
                            }
                        }
                    }
                }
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
            val cycleDaysCfg = config.defaultCycleDays
            val periodDaysCfg = config.defaultPeriodDays
            val nextDate = try {
                if (predictedStr.length >= 10) LocalDate.parse(predictedStr.take(10))
                else if (latestPeriodDate.length >= 10) LocalDate.parse(latestPeriodDate.take(10)).plusDays(cycleDaysCfg.toLong())
                else null
            } catch (_: Exception) { null }
            val startDateParsed = try {
                if (latestPeriodDate.length >= 10) LocalDate.parse(latestPeriodDate.take(10)) else null
            } catch (_: Exception) { null }
            val todayLd = LocalDate.now()
            val daysFromStart = startDateParsed?.let { java.time.temporal.ChronoUnit.DAYS.between(it, todayLd).toInt() }
            val daysToNext = nextDate?.let { java.time.temporal.ChronoUnit.DAYS.between(todayLd, it).toInt() }
            val periodBadge = when {
                daysFromStart != null && daysFromStart in 0 until periodDaysCfg -> "第 ${daysFromStart + 1} 天"
                daysToNext != null && daysToNext > 0 -> "剩 ${daysToNext} 天"
                daysToNext == 0 -> "预计今天"
                daysToNext != null && daysToNext < 0 -> "推迟 ${-daysToNext} 天"
                else -> "未记录"
            }
            val periodTitle = when {
                daysFromStart != null && daysFromStart in 0 until periodDaysCfg -> "经期第 ${daysFromStart + 1} 天"
                daysToNext != null && daysToNext > 0 -> "距下次 $daysToNext 天"
                daysToNext == 0 -> "预计今天开始"
                else -> "生理期"
            }
            val periodSub = if (nextDate != null) "预计 ${nextDate.toString().substring(5)}" else "点进来记一下"
            SketchGridCard(
                modifier = Modifier.weight(1f),
                baseColor = PastelRose,
                stripeColor = PastelRoseStripe,
                icon = Icons.Rounded.Favorite,
                badge = periodBadge,
                title = periodTitle,
                subtitle = periodSub,
                onClick = onGoLife
            )
        }

        // Clean 3-item Mi Band Health Card: Sleep · Heart Rate · Activity
        MiHealthCard(
            miHealth = summary?.miHealth,
            fallbackSteps = summary?.steps,
            fallbackHr = summary?.heartRate,
            fallbackSleepLabel = summary?.sleepStatus?.displayLabel() ?: config.cachedSleepLabel,
            fallbackSleepSummary = summary?.sleepStatus?.summaryLine.orEmpty(),
            accentColor = palette.accent,
            onClick = onGoLife
        )

        // Smart Home (Mi Home via Home Assistant) card
        PastelStripedCard(
            baseColor = PastelWarmGold,
            stripeColor = PastelWarmGoldStripe,
            borderColor = Color(0x22B38653),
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
                        Text("米家 · Home Assistant 已接入", color = TextMuted, fontSize = 11.sp)
                    }
                    Surface(shape = RoundedCornerShape(999.dp), color = Color.White.copy(alpha = 0.85f)) {
                        Text("已连接", color = StatusOk, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp))
                    }
                }
                Text(
                    text = summary?.homeLine?.ifBlank { "点进来看看客厅、厨房、洗烘区的灯光与设备状态。" }
                        ?: "点进来看看客厅、厨房、洗烘区的灯光与设备状态。",
                    color = TextMuted,
                    fontSize = 12.sp,
                    lineHeight = 18.sp
                )
            }
        }

        if (statusMsg.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = AccentCrimsonDark.copy(alpha = 0.08f),
                modifier = Modifier.align(Alignment.CenterHorizontally)
            ) {
                Text(
                    text = statusMsg,
                    color = AccentCrimson,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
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
                    Text(
                        text = badge,
                        color = TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(subtitle, color = TextMuted, fontSize = 11.sp, maxLines = 1)
            }
        }
    }
}

private fun formatLocalIsoHm(raw: String?): String {
    val s = raw?.trim().orEmpty()
    if (s.isBlank()) return ""
    return try {
        val iso = s.replace(" ", "T")
        val withZone = if (iso.endsWith("Z") || iso.contains("+") || Regex("-\\d{2}:\\d{2}$").containsMatchIn(iso)) {
            iso
        } else {
            "${iso}Z"
        }
        val instant = Instant.parse(withZone)
        DateTimeFormatter.ofPattern("MM-dd HH:mm")
            .withZone(ZoneId.systemDefault())
            .format(instant)
    } catch (_: Exception) {
        s.take(16).replace("T", " ")
    }
}

@Composable
private fun MiHealthCard(
    miHealth: MiHealth?,
    fallbackSteps: Int?,
    fallbackHr: Int?,
    fallbackSleepLabel: String,
    fallbackSleepSummary: String,
    accentColor: Color,
    onClick: () -> Unit
) {
    val act = miHealth?.activity
    val hr = miHealth?.heartRate
    val slp = miHealth?.sleepMain
    val nap = miHealth?.sleepNap

    val steps = act?.steps ?: fallbackSteps
    val stepGoal = 8000f
    val stepProgress = ((steps ?: 0) / stepGoal).coerceIn(0f, 1f)

    PastelStripedCard(
        baseColor = PastelMistBlue,
        stripeColor = PastelMistBlueStripe,
        borderColor = Color(0x226A7E99),
        cornerRadius = 22.dp,
        onClick = onClick
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(shape = CircleShape, color = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(28.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.FavoriteBorder, contentDescription = null, tint = accentColor, modifier = Modifier.size(16.dp))
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "今日身体",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                val badge = miHealth?.device?.ifBlank { "手环" } ?: "待同步"
                Surface(shape = RoundedCornerShape(999.dp), color = Color.White.copy(alpha = 0.82f)) {
                    Text(
                        text = badge,
                        color = TextMuted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            // 1. Sleep row
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color.White.copy(alpha = 0.72f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Bedtime, contentDescription = null, tint = Color(0xFF5D6EA3), modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("睡眠", color = TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.weight(1f))
                        if (slp != null) {
                            Text(
                                text = "${slp.startHm} → ${slp.endHm}",
                                color = TextMuted,
                                fontSize = 11.sp
                            )
                        }
                    }
                    if (slp != null) {
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "${slp.hours} 小时",
                                color = TextPrimary,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                            val napTxt = nap?.let { "午睡 ${it.durationMinutes}m" }.orEmpty()
                            val deepTxt = if (slp.deepMinutes > 0) "深睡 ${String.format("%.1f", slp.deepMinutes / 60.0)}h" else ""
                            val sub = listOf(deepTxt, napTxt).filter { it.isNotBlank() }.joinToString(" · ")
                            if (sub.isNotBlank()) {
                                Text(text = sub, color = TextMuted, fontSize = 11.sp, modifier = Modifier.padding(bottom = 2.dp))
                            }
                        }
                        val totalStages = (slp.deepMinutes + slp.lightMinutes + slp.remMinutes).coerceAtLeast(1)
                        val deepW = (slp.deepMinutes.toFloat() / totalStages).coerceAtLeast(0f)
                        val lightW = (slp.lightMinutes.toFloat() / totalStages).coerceAtLeast(0f)
                        val remW = (slp.remMinutes.toFloat() / totalStages).coerceAtLeast(0f)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color(0xFFE6ECF5))
                        ) {
                            if (deepW > 0f) Box(Modifier.weight(deepW).fillMaxHeight().background(Color(0xFF5D6EA3)))
                            if (lightW > 0f) Box(Modifier.weight(lightW).fillMaxHeight().background(Color(0xFF9EB4D8)))
                            if (remW > 0f) Box(Modifier.weight(remW).fillMaxHeight().background(Color(0xFFC5A8D9)))
                        }
                    } else {
                        Text(
                            text = fallbackSleepSummary.ifBlank { fallbackSleepLabel },
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            // 2. Heart rate & 3. Activity side-by-side
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Heart Rate
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color.White.copy(alpha = 0.72f),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Favorite, contentDescription = null, tint = Color(0xFFC86464), modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("心率", color = TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.weight(1f))
                            if (!hr?.latestHm.isNullOrBlank()) {
                                Text(hr!!.latestHm, color = TextMuted, fontSize = 10.sp)
                            }
                        }
                        val bpmNow = hr?.latestBpm ?: fallbackHr
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = bpmNow?.toString() ?: "--",
                                color = TextPrimary,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text("bpm", color = TextMuted, fontSize = 11.sp, modifier = Modifier.padding(bottom = 2.dp))
                        }
                        if (hr != null && hr.samples.size >= 2) {
                            HeartRateSparkline(
                                samples = hr.samples,
                                lineColor = Color(0xFFC86464),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(22.dp)
                            )
                        }
                        val rangeTxt = if (hr?.minBpm != null && hr.maxBpm != null) {
                            "今日 ${hr.minBpm}~${hr.maxBpm}"
                        } else "等待手环同步"
                        Text(rangeTxt, color = TextMuted, fontSize = 10.sp, maxLines = 1)
                    }
                }

                // Activity
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color.White.copy(alpha = 0.72f),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.DirectionsWalk, contentDescription = null, tint = Color(0xFF4D8B6F), modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("活动", color = TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = steps?.toString() ?: "--",
                                color = TextPrimary,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text("步", color = TextMuted, fontSize = 11.sp, modifier = Modifier.padding(bottom = 2.dp))
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color(0xFFE3EFE9))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(stepProgress)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color(0xFF5FA382))
                            )
                        }
                        val kmTxt = act?.distanceMeters?.let { String.format("%.1f km", it / 1000.0) }
                        val kcalTxt = act?.activeKcal?.let { "${it.toInt()} kcal" }
                        val meta = listOfNotNull(kmTxt, kcalTxt).joinToString(" · ")
                        Text(
                            text = meta.ifBlank { "目标 8000 步" },
                            color = TextMuted,
                            fontSize = 10.sp,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeartRateSparkline(
    samples: List<HeartRateSample>,
    lineColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        if (samples.size < 2) return@Canvas
        val minVal = samples.minOf { it.bpm }.toFloat()
        val maxVal = samples.maxOf { it.bpm }.toFloat()
        val span = (maxVal - minVal).coerceAtLeast(6f)
        val w = size.width
        val h = size.height
        val padY = 3f
        val path = Path()
        samples.forEachIndexed { idx, s ->
            val x = w * idx.toFloat() / (samples.size - 1).toFloat()
            val norm = (s.bpm.toFloat() - minVal) / span
            val y = h - padY - norm * (h - padY * 2)
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            color = lineColor.copy(alpha = 0.85f),
            style = Stroke(width = 3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        val last = samples.last()
        val lastNorm = (last.bpm.toFloat() - minVal) / span
        val lastY = h - padY - lastNorm * (h - padY * 2)
        drawCircle(color = lineColor, radius = 4.5f, center = Offset(w, lastY))
    }
}
