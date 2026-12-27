package com.dreamlanding.android.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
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
import com.dreamlanding.android.data.MailboxNote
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
import java.time.LocalDate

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
    var showMailbox by remember { mutableStateOf(false) }
    var mailboxItems by remember { mutableStateOf<List<MailboxNote>>(emptyList()) }
    var mailboxUnread by remember { mutableIntStateOf(0) }
    var localDutyOverride by remember { mutableStateOf<String?>(null) }
    var pokeScale by remember { mutableStateOf(1f) }
    var pokeRotate by remember { mutableStateOf(0f) }
    var pokeIndex by remember { mutableIntStateOf(0) }
    var pokeBubble by remember { mutableStateOf("") }

    val scheduledByDate = remember {
        if (LocalDate.now().dayOfMonth % 2 == 1) "sylus" else "caleb"
    }
    val onDutyAgent = localDutyOverride ?: summary?.duty?.onDuty ?: scheduledByDate
    val isDutyOverride = if (localDutyOverride != null) {
        true
    } else {
        summary?.duty?.isOverride ?: false
    }
    val palette = paletteForAgent(onDutyAgent)
    val isCaleb = onDutyAgent == "caleb"

    val pokeLines = remember(onDutyAgent) {
        if (onDutyAgent == "caleb") {
            listOf(
                "回来啦？苹果给你留着呢。",
                "别硬撑，累了跟哥说。",
                "模型快装好了，再陪我一会儿。",
                "有事随时叫我，一直在呢。"
            )
        } else {
            listOf(
                "嗯，在呢，别戳了。",
                "今晚早点睡，听话。",
                "累了就过来靠着。",
                "梅菲斯特盯着你快递呢。"
            )
        }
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
        val nextArg = if (isDutyOverride && onDutyAgent == targetAgent) null else targetAgent
        val optimistic = nextArg ?: (summary?.duty?.scheduled ?: scheduledByDate)
        localDutyOverride = optimistic
        pokeBubble = ""
        if (!config.isConfigured()) {
            statusMsg = if (nextArg == null) "已恢复单双日轮班" else "今日已切换为${paletteForAgent(optimistic).displayName}"
            return
        }
        scope.launch {
            try {
                api.setDutyOverride(nextArg)
                summary = api.fetchSummary()
                NoteNotifier.checkAndNotify(context, config, summary?.note, summary?.duty?.onDuty)
                mailboxUnread = summary?.mailboxUnreadCount ?: 0
                localDutyOverride = null
                statusMsg = if (nextArg == null) "已恢复单双日轮班" else "今日临时切换：${paletteForAgent(optimistic).displayName}"
            } catch (e: Exception) {
                statusMsg = e.message ?: "切换失败"
            }
        }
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
        }
    }

    // Pick sticker by on-duty character + live pose/sleep state
    val (chibiGifRes, chibiFallbackRes) = when {
        isCaleb && (summary?.sleepStatus?.state == "asleep" || summary?.sleepStatus?.state == "probably_asleep") ->
            R.raw.chibi_caleb_nap to R.drawable.chibi_caleb_nap
        isCaleb && summary?.chibiPose == "busy" ->
            R.raw.chibi_caleb_busy to R.drawable.chibi_caleb_busy
        isCaleb && summary?.chibiPose == "parcel" ->
            R.raw.chibi_caleb_parcel to R.drawable.chibi_caleb_parcel
        isCaleb ->
            R.raw.chibi_caleb_waiting to R.drawable.chibi_caleb_waiting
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
                    text = "Hi ${config.userName} · ${palette.displayName}当班${if (isDutyOverride) "（临时）" else ""}",
                    color = TextMuted,
                    fontSize = 13.sp
                )
            }
            // Compact today-only duty toggle pill (彻 / 昼)
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = CardSurface,
                border = androidx.compose.foundation.BorderStroke(1.dp, DividerSubtle),
                modifier = Modifier.padding(end = 8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    listOf("sylus" to "彻", "caleb" to "昼").forEach { (aid, short) ->
                        val active = onDutyAgent == aid
                        val p = paletteForAgent(aid)
                        Surface(
                            onClick = { switchDuty(aid) },
                            shape = RoundedCornerShape(999.dp),
                            color = if (active) p.accent else Color.Transparent
                        ) {
                            Text(
                                text = short,
                                color = if (active) Color.White else TextMuted,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }
            Surface(
                onClick = { refresh(false) },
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
                            val syncHm = s?.updatedAt?.take(16)?.replace("T", " ").orEmpty()
                            if (syncHm.isNotBlank()) {
                                DetailBullet("上次同步：$syncHm")
                            }
                        }
                    }
                }
            }
        }

        // Wide On-Duty Sticky Note Banner (right below Hero, above 2x2 grid) + Folded Mailbox
        val offDutyPalette = paletteForAgent(if (onDutyAgent == "caleb") "sylus" else "caleb")
        val noteText = summary?.note?.message?.takeIf { it.isNotBlank() }
            ?: if (isCaleb) "今天轮到哥哥当班，还没塞新纸条，先好好吃饭。" else config.cachedNote
        val noteTime = summary?.note?.updatedAt?.take(16)?.replace("T", " ").orEmpty()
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
                                                text = m.createdAt.take(16).replace("T", " "),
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

        // Dedicated live Health & Sleep strip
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
