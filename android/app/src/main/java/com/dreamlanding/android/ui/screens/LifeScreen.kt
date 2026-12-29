package com.dreamlanding.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dreamlanding.android.data.*
import com.dreamlanding.android.services.HealthConnectReader
import com.dreamlanding.android.services.HealthSnapshot
import com.dreamlanding.android.ui.theme.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

private val FlowOptions = listOf(
    "spotting" to "点滴",
    "light" to "少",
    "normal" to "中",
    "heavy" to "多",
    "very_heavy" to "超多"
)

private val PainOptions = listOf("无", "轻", "中", "较疼", "剧痛")

private val SymptomOptions = listOf(
    "小腹坠胀", "腰酸", "头痛", "偏头痛", "乏力", "情绪低落", "胸胀", "长痘", "失眠"
)

private fun flowLabel(key: String): String =
    FlowOptions.firstOrNull { it.first == key }?.second ?: key

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LifeScreen(config: ConfigStore, api: DreamApiClient) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var subTab by remember { mutableIntStateOf(0) }
    var statusMsg by remember { mutableStateOf("") }

    var sleep by remember { mutableStateOf<SleepStatus?>(null) }
    var miHealth by remember { mutableStateOf<MiHealth?>(null) }
    var healthSnap by remember { mutableStateOf(HealthSnapshot()) }
    var periods by remember { mutableStateOf<List<PeriodItem>>(emptyList()) }
    var periodSummary by remember { mutableStateOf<PeriodSummary?>(null) }
    var shifts by remember { mutableStateOf<List<ShiftItem>>(emptyList()) }

    // Period tracker state (defaults: 26-day cycle, 4-day period, ovulation enabled)
    var cycleDays by remember { mutableIntStateOf(config.defaultCycleDays) }
    var periodDays by remember { mutableIntStateOf(config.defaultPeriodDays) }
    var showOvulation by remember { mutableStateOf(config.showOvulation) }

    var periodMonth by remember { mutableStateOf(YearMonth.now()) }
    var periodStart by remember { mutableStateOf(LocalDate.now().toString()) }
    var periodEnd by remember { mutableStateOf("") }
    var selectedFlow by remember { mutableStateOf("normal") }
    var selectedPain by remember { mutableStateOf("无") }
    var selectedSymptoms by remember { mutableStateOf<Set<String>>(emptySet()) }
    var periodNote by remember { mutableStateOf("") }

    // Shift state
    var shiftMonth by remember { mutableStateOf(YearMonth.now()) }
    var shiftDate by remember { mutableStateOf(LocalDate.now().toString()) }
    var shiftLabel by remember { mutableStateOf("") }
    var shiftNote by remember { mutableStateOf("") }

    fun loadAll() {
        if (!config.isConfigured()) return
        scope.launch {
            try {
                healthSnap = HealthConnectReader.readLatest(context)
                val sum = runCatching { api.fetchSummary() }.getOrNull()
                miHealth = sum?.miHealth
                sleep = sum?.sleepStatus ?: api.fetchSleepStatus()
                val (pList, pSum) = api.fetchPeriods()
                periods = pList
                periodSummary = pSum
                shifts = api.fetchShifts()
            } catch (e: Exception) {
                statusMsg = e.message ?: "加载失败"
            }
        }
    }

    LaunchedEffect(Unit) { loadAll() }

    // Compute real cycle predictions (works even with 1 record using default 26/4!)
    val effectiveCycleDays = periodSummary?.avgCycleDays?.toIntOrNull()?.takeIf { it in 15..60 } ?: cycleDays
    val latestStart = remember(periods) {
        periods.mapNotNull {
            try { LocalDate.parse(it.startDate.take(10)) } catch (_: Exception) { null }
        }.maxOrNull()
    }
    val nextStartDate = remember(latestStart, effectiveCycleDays, periodSummary) {
        periodSummary?.predictedNextStart?.takeIf { it.length >= 10 }?.let {
            try { LocalDate.parse(it.take(10)) } catch (_: Exception) { null }
        } ?: latestStart?.plusDays(effectiveCycleDays.toLong())
    }
    val ovulationDay = remember(nextStartDate) { nextStartDate?.minusDays(14) }

    val periodDateSet = remember(periods, periodDays) {
        val set = mutableSetOf<String>()
        periods.forEach { p ->
            try {
                val start = LocalDate.parse(p.startDate.take(10))
                val end = if (p.endDate.isNotBlank()) {
                    LocalDate.parse(p.endDate.take(10))
                } else start.plusDays((periodDays - 1).coerceAtLeast(0).toLong())
                var d = start
                var guard = 0
                while (!d.isAfter(end) && guard < 14) {
                    set.add(d.toString())
                    d = d.plusDays(1)
                    guard++
                }
            } catch (_: Exception) {
                if (p.startDate.isNotBlank()) set.add(p.startDate.take(10))
            }
        }
        set
    }

    val predictedDateSet = remember(nextStartDate, periodDays) {
        val set = mutableSetOf<String>()
        if (nextStartDate != null) {
            for (i in 0 until periodDays) {
                set.add(nextStartDate.plusDays(i.toLong()).toString())
            }
        }
        set
    }

    val fertileDateSet = remember(ovulationDay) {
        val set = mutableSetOf<String>()
        if (ovulationDay != null) {
            for (i in -3..1) {
                set.add(ovulationDay.plusDays(i.toLong()).toString())
            }
        }
        set
    }

    val today = LocalDate.now()
    val cycleBannerTitle = remember(latestStart, nextStartDate, periodDateSet, ovulationDay) {
        when {
            today.toString() in periodDateSet && latestStart != null -> {
                val day = ChronoUnit.DAYS.between(latestStart, today).toInt() + 1
                "经期第 ${day.coerceAtLeast(1)} 天"
            }
            ovulationDay != null && today == ovulationDay -> "今天是预计排卵日"
            nextStartDate != null -> {
                val diff = ChronoUnit.DAYS.between(today, nextStartDate).toInt()
                when {
                    diff > 0 -> "距离下次还有 $diff 天"
                    diff == 0 -> "预计今天开始"
                    else -> "已推迟 ${-diff} 天"
                }
            }
            else -> "记下最近一次开始日期"
        }
    }

    val shiftByDate = remember(shifts) { shifts.associateBy { it.shiftDate } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgObsidian)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("生活记录", color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text("健康快照 · 睡眠 · 经期日历 · 排班日历", color = TextMuted, fontSize = 12.sp)
            }
            Surface(onClick = { loadAll() }, shape = CircleShape, color = CardSurface, modifier = Modifier.size(38.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = TextPrimary, modifier = Modifier.size(20.dp))
                }
            }
        }

        // Top live health snapshot bar (prefer Mi Band 9 Pro cloud data)
        PastelStripedCard(baseColor = PastelMistBlue, stripeColor = PastelMistBlueStripe) {
            val topSteps = miHealth?.activity?.steps ?: healthSnap.steps
            val topHr = miHealth?.heartRate?.latestBpm ?: healthSnap.heartRate
            val topHrHm = miHealth?.heartRate?.latestHm.orEmpty()
            val topSleepH = miHealth?.sleepMain?.hours ?: healthSnap.sleepHours
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                HealthMetric("今日活动", topSteps?.let { "$it 步" } ?: "—")
                HealthMetric(
                    if (topHrHm.isNotBlank()) "心率 $topHrHm" else "最近心率",
                    topHr?.let { "$it bpm" } ?: "—"
                )
                HealthMetric("昨晚睡眠", topSleepH?.let { "${it}h" } ?: (sleep?.displayLabel() ?: "—"))
            }
        }

        TabRow(selectedTabIndex = subTab, containerColor = CardSurface, contentColor = AccentCrimson) {
            Tab(selected = subTab == 0, onClick = { subTab = 0 }, text = { Text("睡眠") })
            Tab(selected = subTab == 1, onClick = { subTab = 1 }, text = { Text("经期") })
            Tab(selected = subTab == 2, onClick = { subTab = 2 }, text = { Text("排班") })
        }

        if (statusMsg.isNotBlank()) {
            Text(statusMsg, color = AccentCrimson, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 4.dp))
        }

        when (subTab) {
            0 -> {
                val miSlp = miHealth?.sleepMain
                val miNap = miHealth?.sleepNap
                val miHr = miHealth?.heartRate
                val miAct = miHealth?.activity

                if (miSlp != null) {
                    PastelStripedCard(baseColor = PastelMistBlue, stripeColor = PastelMistBlueStripe) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "昨晚睡眠 · ${miSlp.hours} 小时",
                                    color = TextPrimary,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                Surface(shape = RoundedCornerShape(999.dp), color = Color.White.copy(alpha = 0.85f)) {
                                    Text(
                                        miHealth?.device?.ifBlank { "手环实测" } ?: "手环实测",
                                        color = TextMuted,
                                        fontSize = 10.sp,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            Text(
                                "入睡 ${miSlp.startHm} → 起床 ${miSlp.endHm}",
                                color = TextMuted,
                                fontSize = 13.sp
                            )
                            val totalStages = (miSlp.deepMinutes + miSlp.lightMinutes + miSlp.remMinutes).coerceAtLeast(1)
                            val deepW = (miSlp.deepMinutes.toFloat() / totalStages).coerceAtLeast(0f)
                            val lightW = (miSlp.lightMinutes.toFloat() / totalStages).coerceAtLeast(0f)
                            val remW = (miSlp.remMinutes.toFloat() / totalStages).coerceAtLeast(0f)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color(0xFFE6ECF5))
                            ) {
                                if (deepW > 0f) Box(Modifier.weight(deepW).fillMaxHeight().background(Color(0xFF5D6EA3)))
                                if (lightW > 0f) Box(Modifier.weight(lightW).fillMaxHeight().background(Color(0xFF9EB4D8)))
                                if (remW > 0f) Box(Modifier.weight(remW).fillMaxHeight().background(Color(0xFFC5A8D9)))
                            }
                            val stageParts = buildList {
                                if (miSlp.deepMinutes > 0) add("深睡 ${String.format("%.1f", miSlp.deepMinutes / 60.0)}h")
                                if (miSlp.lightMinutes > 0) add("浅睡 ${String.format("%.1f", miSlp.lightMinutes / 60.0)}h")
                                if (miSlp.remMinutes > 0) add("REM ${String.format("%.1f", miSlp.remMinutes / 60.0)}h")
                            }
                            if (stageParts.isNotEmpty()) {
                                Text(stageParts.joinToString(" · "), color = TextMuted, fontSize = 12.sp)
                            }
                            if (miNap != null) {
                                Text(
                                    "今日午睡：${miNap.durationMinutes} 分钟（${miNap.startHm} → ${miNap.endHm}）",
                                    color = TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            val extraBits = buildList {
                                if (miHr?.minBpm != null && miHr.maxBpm != null) {
                                    add("心率今日 ${miHr.minBpm}~${miHr.maxBpm} bpm" + (miHr.restingBpm?.let { "（静息 $it）" } ?: ""))
                                }
                                if (miAct?.distanceMeters != null || miAct?.activeKcal != null) {
                                    val km = miAct.distanceMeters?.let { String.format("%.1fkm", it / 1000.0) }
                                    val kc = miAct.activeKcal?.let { "${it.toInt()}千卡" }
                                    add("活动 " + listOfNotNull(km, kc).joinToString(" / "))
                                }
                            }
                            if (extraBits.isNotEmpty()) {
                                Text(extraBits.joinToString(" · "), color = TextMuted, fontSize = 11.sp)
                            }
                        }
                    }
                }

                PastelStripedCard(baseColor = PastelMistBlue, stripeColor = PastelMistBlueStripe) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "手机当前状态：${sleep?.displayLabel() ?: config.cachedSleepLabel}",
                            color = TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (miSlp == null && !sleep?.summaryLine.isNullOrBlank()) {
                            Text(sleep!!.summaryLine, color = TextMuted, fontSize = 13.sp)
                        }
                        Text(
                            "充电中：${if (sleep?.isCharging == true) "是" else "否"} · 静置：${sleep?.silentMinutes ?: "-"} 分钟",
                            color = TextMuted,
                            fontSize = 12.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    scope.launch {
                                        try {
                                            api.sendSleepSignal("sleep_start", "manual_android")
                                            statusMsg = "晚安，已记下你准备睡了"
                                            loadAll()
                                        } catch (e: Exception) {
                                            statusMsg = e.message ?: "上报失败"
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = AccentCrimsonDark)
                            ) { Text("我要睡了") }
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        try {
                                            api.sendSleepSignal("wake_up", "manual_android")
                                            statusMsg = "早安，已记下你醒了"
                                            loadAll()
                                        } catch (e: Exception) {
                                            statusMsg = e.message ?: "上报失败"
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(999.dp)
                            ) { Text("我醒了") }
                        }
                        Text(
                            "已接入 Gadgetbridge → Health Connect：步数、心率、睡眠优先采用手环真实数据，没有时自动退回手机端推断。",
                            color = TextMuted,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            1 -> {
                // Cycle Summary Card
                PastelStripedCard(baseColor = PastelRose, stripeColor = PastelRoseStripe) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(cycleBannerTitle, color = AccentCrimson, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    text = buildString {
                                        append("周期 ${effectiveCycleDays}天 · 经期 ${periodDays}天")
                                        if (nextStartDate != null) append(" · 下次预计 $nextStartDate")
                                    },
                                    color = TextMuted,
                                    fontSize = 12.sp
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("排卵期", color = TextPrimary, fontSize = 12.sp)
                                Switch(
                                    checked = showOvulation,
                                    onCheckedChange = {
                                        showOvulation = it
                                        config.showOvulation = it
                                    }
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                SmallStepChip("周期 $cycleDays") {
                                    cycleDays = if (cycleDays >= 35) 21 else cycleDays + 1
                                    config.defaultCycleDays = cycleDays
                                }
                                SmallStepChip("经期 $periodDays") {
                                    periodDays = if (periodDays >= 8) 3 else periodDays + 1
                                    config.defaultPeriodDays = periodDays
                                }
                            }
                        }
                        // Legend
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            LegendDot(AccentCrimson, "已记录")
                            LegendDot(Color(0xFFD98B96), "预测经期")
                            if (showOvulation) LegendDot(Color(0xFF9B7BB8), "排卵/易孕")
                        }
                    }
                }

                // Period Calendar
                MonthCalendarCard(
                    yearMonth = periodMonth,
                    selectedDate = periodStart,
                    baseColor = CardSurface,
                    stripeColor = PastelRoseStripe.copy(alpha = 0.3f),
                    onPrevMonth = { periodMonth = periodMonth.minusMonths(1) },
                    onNextMonth = { periodMonth = periodMonth.plusMonths(1) },
                    onSelectDate = { dateStr -> periodStart = dateStr },
                    badgeProvider = { dateStr ->
                        when {
                            dateStr in periodDateSet -> CalendarBadge("经期", AccentCrimson, true)
                            dateStr in predictedDateSet -> CalendarBadge("预", Color(0xFFC97582), true)
                            showOvulation && ovulationDay != null && dateStr == ovulationDay.toString() ->
                                CalendarBadge("排卵", Color(0xFF8362A3), true)
                            showOvulation && dateStr in fertileDateSet ->
                                CalendarBadge("易孕", Color(0xFF9B7BB8), false)
                            else -> null
                        }
                    }
                )

                // Active (open) period without an end date, if any
                val openPeriod = remember(periods) {
                    periods.firstOrNull { it.endDate.isBlank() }
                }

                // Flow / Pain / Symptoms picker card (one-tap Start / End, zero manual date typing!)
                PastelStripedCard(baseColor = CardSurface, stripeColor = CardSurfaceAlt) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = if (openPeriod != null) {
                                "当前选中：$periodStart（经期开始于 ${openPeriod.startDate}）"
                            } else {
                                "当前选中：$periodStart"
                            },
                            color = TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )

                        // One-tap Start / End buttons
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    scope.launch {
                                        try {
                                            val parts = mutableListOf<String>()
                                            if (selectedPain != "无") parts.add("疼痛:$selectedPain")
                                            if (selectedSymptoms.isNotEmpty()) parts.add("症状:${selectedSymptoms.joinToString("、")}")
                                            if (periodNote.isNotBlank()) parts.add(periodNote.trim())
                                            val packedNote = parts.joinToString(" | ")
                                            api.addPeriod(periodStart.trim(), "", selectedFlow, packedNote)
                                            periodNote = ""
                                            selectedPain = "无"
                                            selectedSymptoms = emptySet()
                                            statusMsg = "已记下：$periodStart 开始"
                                            loadAll()
                                        } catch (e: Exception) {
                                            statusMsg = e.message ?: "保存失败"
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = AccentCrimson),
                                modifier = Modifier.weight(1f)
                            ) { Text("这天开始了") }

                            Button(
                                onClick = {
                                    val target = openPeriod ?: periods.firstOrNull()
                                    if (target == null) {
                                        statusMsg = "请先点一次「这天开始了」"
                                        return@Button
                                    }
                                    if (periodStart < target.startDate) {
                                        statusMsg = "结束日期不能早于开始日期（${target.startDate}）"
                                        return@Button
                                    }
                                    scope.launch {
                                        try {
                                            api.syncPeriods(listOf(target.startDate to periodStart.trim()))
                                            statusMsg = "已标记结束到 $periodStart"
                                            loadAll()
                                        } catch (e: Exception) {
                                            statusMsg = e.message ?: "更新失败"
                                        }
                                    }
                                },
                                enabled = periods.isNotEmpty(),
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = AccentCrimsonDark),
                                modifier = Modifier.weight(1f)
                            ) { Text("结束到这天") }
                        }

                        Text("点上面日历切换日期即可，无需手输数字。", color = TextMuted, fontSize = 11.sp)

                        Text("出血量", color = TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            FlowOptions.forEach { (key, label) ->
                                FilterChip(
                                    selected = selectedFlow == key,
                                    onClick = { selectedFlow = key },
                                    label = { Text(label, fontSize = 12.sp) }
                                )
                            }
                        }

                        Text("疼痛程度", color = TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            PainOptions.forEach { label ->
                                FilterChip(
                                    selected = selectedPain == label,
                                    onClick = { selectedPain = label },
                                    label = { Text(label, fontSize = 12.sp) }
                                )
                            }
                        }

                        Text("常见症状（可多选）", color = TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            SymptomOptions.forEach { sym ->
                                val picked = sym in selectedSymptoms
                                FilterChip(
                                    selected = picked,
                                    onClick = {
                                        selectedSymptoms = if (picked) selectedSymptoms - sym else selectedSymptoms + sym
                                    },
                                    label = { Text(sym, fontSize = 12.sp) }
                                )
                            }
                        }

                        OutlinedTextField(
                            value = periodNote,
                            onValueChange = { periodNote = it },
                            label = { Text("补充备注（可选）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        try {
                                            val snap = HealthConnectReader.readLatest(context)
                                            if (snap.periods.isEmpty()) {
                                                statusMsg = "HC 里没有历史经期，可以直接点日历 +「这天开始了」"
                                            } else {
                                                api.syncPeriods(snap.periods.map { it.startDate to it.endDate })
                                                statusMsg = "已从 HC 同步 ${snap.periods.size} 条"
                                                loadAll()
                                            }
                                        } catch (e: Exception) {
                                            statusMsg = e.message ?: "同步失败"
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(999.dp)
                            ) { Text("HC 同步", fontSize = 12.sp) }
                        }
                    }
                }

                periods.forEach { p ->
                    PastelStripedCard(baseColor = CardSurface, stripeColor = CardSurfaceAlt) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    "${p.startDate}${if (p.endDate.isNotBlank()) " ~ ${p.endDate}" else ""} · 量:${flowLabel(p.flow)}",
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.sp
                                )
                                if (p.note.isNotBlank()) Text(p.note, color = TextMuted, fontSize = 12.sp)
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    try {
                                        api.deletePeriod(p.id)
                                        loadAll()
                                    } catch (e: Exception) {
                                        statusMsg = e.message ?: "删除失败"
                                    }
                                }
                            }) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "删除", tint = TextMuted) }
                        }
                    }
                }
            }

            2 -> {
                // Shift Calendar
                MonthCalendarCard(
                    yearMonth = shiftMonth,
                    selectedDate = shiftDate,
                    baseColor = PastelWarmGold,
                    stripeColor = PastelWarmGoldStripe,
                    onPrevMonth = { shiftMonth = shiftMonth.minusMonths(1) },
                    onNextMonth = { shiftMonth = shiftMonth.plusMonths(1) },
                    onSelectDate = { dateStr ->
                        shiftDate = dateStr
                        shiftLabel = shiftByDate[dateStr]?.rawLabel.orEmpty()
                        shiftNote = shiftByDate[dateStr]?.note.orEmpty()
                    },
                    badgeProvider = { dateStr ->
                        val s = shiftByDate[dateStr] ?: return@MonthCalendarCard null
                        val txt = s.shortLabel.ifBlank { s.rawLabel.take(2) }
                        val col = if (s.isRest) StatusOk else AccentCrimson
                        CalendarBadge(txt, col, !s.isRest)
                    }
                )

                PastelStripedCard(baseColor = CardSurface, stripeColor = CardSurfaceAlt) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("选中日期：$shiftDate", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("白班", "夜班", "休息", "加班").forEach { preset ->
                                FilterChip(
                                    selected = shiftLabel == preset,
                                    onClick = { shiftLabel = preset },
                                    label = { Text(preset, fontSize = 12.sp) }
                                )
                            }
                        }
                        OutlinedTextField(
                            value = shiftLabel,
                            onValueChange = { shiftLabel = it },
                            label = { Text("自定义班次/安排") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = shiftNote,
                            onValueChange = { shiftNote = it },
                            label = { Text("备注（可选）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    if (shiftLabel.isBlank()) return@Button
                                    scope.launch {
                                        try {
                                            api.upsertShift(shiftDate.trim(), shiftLabel.trim(), shiftNote.trim())
                                            statusMsg = "已保存 $shiftDate：$shiftLabel"
                                            loadAll()
                                        } catch (e: Exception) {
                                            statusMsg = e.message ?: "保存失败"
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = AccentCrimsonDark)
                            ) { Text("保存排班") }
                            if (shiftByDate.containsKey(shiftDate)) {
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            try {
                                                api.deleteShift(shiftDate)
                                                shiftLabel = ""
                                                shiftNote = ""
                                                statusMsg = "已清除 $shiftDate 排班"
                                                loadAll()
                                            } catch (e: Exception) {
                                                statusMsg = e.message ?: "删除失败"
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(999.dp)
                                ) { Text("清除", fontSize = 12.sp) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SmallStepChip(text: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = Color.White.copy(alpha = 0.85f)
    ) {
        Text(
            text = "$text ▾",
            color = TextPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(label, color = TextMuted, fontSize = 11.sp)
    }
}

private data class CalendarBadge(
    val text: String,
    val color: Color,
    val highlightBg: Boolean
)

@Composable
private fun MonthCalendarCard(
    yearMonth: YearMonth,
    selectedDate: String,
    baseColor: Color,
    stripeColor: Color,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onSelectDate: (String) -> Unit,
    badgeProvider: (String) -> CalendarBadge?
) {
    val todayStr = remember { LocalDate.now().toString() }
    val firstDay = yearMonth.atDay(1)
    val leadingBlanks = firstDay.dayOfWeek.value - 1
    val daysInMonth = yearMonth.lengthOfMonth()
    val totalCells = leadingBlanks + daysInMonth
    val rows = (totalCells + 6) / 7
    val weekHeaders = listOf("一", "二", "三", "四", "五", "六", "日")

    PastelStripedCard(baseColor = baseColor, stripeColor = stripeColor, cornerRadius = 22.dp) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onPrevMonth, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = "上个月", tint = TextPrimary)
                }
                Text(
                    text = "${yearMonth.year}年${yearMonth.monthValue}月",
                    color = TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                IconButton(onClick = onNextMonth, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.ChevronRight, contentDescription = "下个月", tint = TextPrimary)
                }
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                weekHeaders.forEach { d ->
                    Text(
                        text = d,
                        color = TextMuted,
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            for (r in 0 until rows) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    for (c in 0..6) {
                        val cellIdx = r * 7 + c
                        val dayNum = cellIdx - leadingBlanks + 1
                        if (dayNum < 1 || dayNum > daysInMonth) {
                            Spacer(modifier = Modifier.weight(1f).height(44.dp))
                        } else {
                            val dateStr = yearMonth.atDay(dayNum).toString()
                            val isSelected = dateStr == selectedDate
                            val isToday = dateStr == todayStr
                            val badge = badgeProvider(dateStr)
                            val bgColor = when {
                                isSelected -> AccentCrimsonDark
                                badge?.highlightBg == true -> badge.color.copy(alpha = 0.18f)
                                else -> Color.White.copy(alpha = 0.55f)
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(bgColor)
                                    .then(
                                        if (isToday && !isSelected) Modifier.border(1.dp, AccentCrimson, RoundedCornerShape(10.dp))
                                        else Modifier
                                    )
                                    .clickable { onSelectDate(dateStr) },
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = "$dayNum",
                                    color = if (isSelected) Color.White else TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Normal
                                )
                                if (badge != null) {
                                    Text(
                                        text = badge.text,
                                        color = if (isSelected) Color.White else badge.color,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HealthMetric(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value, color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text(label, color = TextMuted, fontSize = 11.sp)
    }
}
