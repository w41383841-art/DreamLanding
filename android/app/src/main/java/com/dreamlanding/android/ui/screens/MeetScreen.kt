package com.dreamlanding.android.ui.screens

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dreamlanding.android.R
import com.dreamlanding.android.data.*
import com.dreamlanding.android.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@Composable
fun MeetScreen(
    config: ConfigStore,
    homelandApi: HomelandApiClient,
    imageCache: HomelandImageCache,
    initialCharId: String? = null,
    onBackHome: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val activeCharId = "qinche"
    var darkMode by remember { mutableStateOf(config.meetDarkMode) }
    var messages by remember(activeCharId) {
        mutableStateOf(homelandApi.loadCachedMeetHistory(activeCharId))
    }
    var scenes by remember(activeCharId) {
        mutableStateOf(homelandApi.loadCachedScenes(activeCharId))
    }
    var selectedScene by remember(activeCharId) { mutableStateOf<HomelandScene?>(null) }
    var sceneBitmap by remember(activeCharId) { mutableStateOf<Bitmap?>(null) }
    var showScenePicker by remember { mutableStateOf(false) }
    var status by remember(activeCharId) { mutableStateOf<HomelandStatus?>(null) }
    var inputText by remember { mutableStateOf("") }
    var syncing by remember { mutableStateOf(false) }
    var loadingEarlier by remember { mutableStateOf(false) }
    var hasMoreEarlier by remember(activeCharId) { mutableStateOf(true) }
    var errorBanner by remember { mutableStateOf("") }

    val listState = rememberLazyListState()
    val isCaleb = false

    // Palette preserves our own 7843 dark atmosphere + Guichu warm-linen day mode
    val accentColor = AccentCrimson
    val bgBase = if (darkMode) Color(0xFF140D0E) else BgObsidian
    val topBarBg = if (darkMode) Color(0xD91D1314) else CardSurface.copy(alpha = 0.94f)
    val assistantBubbleBg = if (darkMode) Color(0xE024181A) else CardSurface.copy(alpha = 0.94f)
    val userBubbleBg = if (darkMode) Color(0xDD5A262D) else PastelRose
    val primaryInk = if (darkMode) Color(0xFFF3ECE7) else TextPrimary
    val mutedInk = if (darkMode) Color(0xFFB3A7A1) else TextMuted
    val charAvatarRes = R.drawable.avatar_sylus
    val charDisplayName = "秦彻"

    // Resolve scene image whenever selectedScene or scenes list changes
    LaunchedEffect(activeCharId, selectedScene, scenes) {
        val target = selectedScene ?: run {
            val latestSceneLabel = messages.lastOrNull { it.scene.isNotBlank() }?.scene
            scenes.firstOrNull { it.label == latestSceneLabel } ?: scenes.firstOrNull()
        }
        if (target != null && target.url.isNotBlank()) {
            val full = homelandApi.fullUrl(target.url)
            sceneBitmap = imageCache.getMemoryCached(full, 1080) ?: imageCache.loadBitmap(full, 1080)
        } else {
            sceneBitmap = null
        }
    }

    // Initial load + foreground 2.5s fast poll (auto-cancels on leaving MeetScreen / background)
    LaunchedEffect(activeCharId) {
        syncing = true
        errorBanner = ""
        try {
            val loadedScenes = homelandApi.fetchScenes(activeCharId)
            scenes = loadedScenes
            val fresh = homelandApi.fetchMeetHistory(activeCharId, limit = 30)
            if (fresh.isNotEmpty()) {
                val pendingLocals = messages.filter { it.isLocalOptimistic && it.status == "failed" }
                messages = (fresh + pendingLocals).distinctBy { it.localId ?: "seq_${it.seq}" }
                hasMoreEarlier = fresh.size >= 30
                listState.scrollToItem(messages.lastIndex.coerceAtLeast(0))
            }
            status = homelandApi.fetchStatus(activeCharId)
        } catch (e: Exception) {
            errorBanner = e.message ?: "连接 7843 失败，当前展示本地缓存"
        } finally {
            syncing = false
        }

        // Foreground 2.5s incremental poll
        while (true) {
            delay(2500L)
            try {
                val lastServerSeq = messages.filter { !it.isLocalOptimistic && it.seq > 0 }.maxOfOrNull { it.seq } ?: 0L
                val delta = if (lastServerSeq > 0L) {
                    homelandApi.fetchMeetHistory(activeCharId, afterSeq = lastServerSeq, limit = 50)
                } else {
                    homelandApi.fetchMeetHistory(activeCharId, limit = 30)
                }
                if (delta.isNotEmpty()) {
                    val serverSeqs = delta.map { it.seq }.toSet()
                    val merged = (messages.filter { m ->
                        if (m.isLocalOptimistic) {
                            m.status == "failed"
                        } else {
                            m.seq !in serverSeqs
                        }
                    } + delta).sortedBy { if (it.seq > 0) it.seq else Long.MAX_VALUE }
                    messages = merged
                    homelandApi.saveCachedMeetHistory(activeCharId, merged)
                    listState.animateScrollToItem(merged.lastIndex.coerceAtLeast(0))
                }
                status = homelandApi.fetchStatus(activeCharId)
                if (errorBanner.isNotBlank()) errorBanner = ""
            } catch (_: Exception) {
            }
        }
    }

    fun loadEarlier() {
        if (loadingEarlier || !hasMoreEarlier) return
        val earliestSeq = messages.filter { !it.isLocalOptimistic && it.seq > 0 }.minOfOrNull { it.seq } ?: return
        scope.launch {
            loadingEarlier = true
            try {
                val prevFirstIdx = listState.firstVisibleItemIndex
                val prevOffset = listState.firstVisibleItemScrollOffset
                val older = homelandApi.fetchMeetHistory(activeCharId, beforeSeq = earliestSeq, limit = 25)
                if (older.isEmpty()) {
                    hasMoreEarlier = false
                } else {
                    val existingSeqs = messages.map { it.seq }.toSet()
                    val filtered = older.filter { it.seq !in existingSeqs }
                    if (filtered.isEmpty()) {
                        hasMoreEarlier = false
                    } else {
                        messages = filtered + messages
                        // Keep reading anchor steady when prepending older messages
                        listState.scrollToItem(prevFirstIdx + filtered.size, prevOffset)
                    }
                }
            } catch (e: Exception) {
                errorBanner = e.message ?: "加载更早记录失败"
            } finally {
                loadingEarlier = false
            }
        }
    }

    fun sendOrRetry(text: String, retryLocalId: String? = null) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val lid = retryLocalId ?: UUID.randomUUID().toString()
        val sceneLabel = selectedScene?.label.orEmpty()
        val optimistic = MeetMessage(
            seq = -1L,
            charId = activeCharId,
            role = "user",
            content = trimmed,
            scene = sceneLabel,
            status = "pending",
            createdAt = System.currentTimeMillis() / 1000.0,
            isLocalOptimistic = true,
            localId = lid
        )
        messages = messages.filterNot { it.localId == lid } + optimistic
        if (retryLocalId == null) inputText = ""

        scope.launch {
            listState.animateScrollToItem(messages.lastIndex.coerceAtLeast(0))
            try {
                val seq = homelandApi.sendMeetMessage(
                    charId = activeCharId,
                    content = trimmed,
                    scene = sceneLabel
                )
                val confirmed = optimistic.copy(seq = seq, status = "done", isLocalOptimistic = false)
                messages = messages.map { if (it.localId == lid) confirmed else it }
                homelandApi.saveCachedMeetHistory(activeCharId, messages)
                errorBanner = ""
            } catch (e: Exception) {
                // Never swallow text: mark failed for one-tap retry
                messages = messages.map {
                    if (it.localId == lid) it.copy(status = "failed") else it
                }
                errorBanner = "发送失败，已保留原消息，点气泡下方「重试」即可"
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgBase)
    ) {
        // Cached real-scene backdrop image with atmospheric scrim
        sceneBitmap?.let { bmp ->
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = selectedScene?.label,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                alpha = if (darkMode) 0.34f else 0.16f
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                bgBase.copy(alpha = if (darkMode) 0.72f else 0.78f),
                                bgBase.copy(alpha = if (darkMode) 0.56f else 0.70f),
                                bgBase.copy(alpha = if (darkMode) 0.88f else 0.90f)
                            )
                        )
                    )
            )
        }

        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar: Back + Character Switcher + Scene Chip + Dark/Light toggle
            Surface(
                color = topBarBg,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(onClick = onBackHome, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.ArrowBack, contentDescription = "返回首页", tint = primaryInk)
                        }

                        Text(
                            text = "秦彻 · 见面室",
                            color = primaryInk,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )

                        Spacer(Modifier.weight(1f))

                        // Scene selector button
                        Surface(
                            onClick = { showScenePicker = !showScenePicker },
                            shape = RoundedCornerShape(999.dp),
                            color = accentColor.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Rounded.Place, contentDescription = "场景", tint = accentColor, modifier = Modifier.size(13.dp))
                                Text(
                                    text = selectedScene?.label ?: "换场景",
                                    color = primaryInk,
                                    fontSize = 11.sp,
                                    maxLines = 1
                                )
                            }
                        }

                        // Dark / Warm-linen theme toggle
                        IconButton(
                            onClick = {
                                darkMode = !darkMode
                                config.meetDarkMode = darkMode
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = if (darkMode) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                contentDescription = "切换暗夜/暖纸",
                                tint = mutedInk,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    // Status sub-line
                    val statusHint = buildString {
                        if (syncing) append("同步中… ")
                        if (status?.typing == true) append("${charDisplayName}正在回复…")
                        else if (!status?.scheduleLabel.isNullOrBlank()) append(status?.scheduleLabel)
                    }
                    if (statusHint.isNotBlank()) {
                        Text(
                            text = statusHint,
                            color = mutedInk,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(start = 42.dp, top = 2.dp)
                        )
                    }

                    // Expandable scene strip
                    AnimatedVisibility(visible = showScenePicker && scenes.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            scenes.forEach { sc ->
                                val picked = selectedScene?.file == sc.file
                                Surface(
                                    onClick = {
                                        selectedScene = if (picked) null else sc
                                        showScenePicker = false
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (picked) accentColor else assistantBubbleBg,
                                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.28f))
                                ) {
                                    Text(
                                        text = sc.label,
                                        color = if (picked) Color.White else primaryInk,
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (errorBanner.isNotBlank()) {
                Surface(
                    color = AccentAmber.copy(alpha = 0.20f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = errorBanner,
                        color = primaryInk,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }

            // Messages stream
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (hasMoreEarlier && messages.isNotEmpty()) {
                    item(key = "load_earlier") {
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            TextButton(onClick = { loadEarlier() }, enabled = !loadingEarlier) {
                                Text(
                                    text = if (loadingEarlier) "正在翻阅更早记录…" else "加载更早记录",
                                    color = mutedInk,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }

                if (messages.isEmpty() && !syncing) {
                    item(key = "empty_meet") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 48.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Image(
                                painter = painterResource(R.drawable.chibi_vinyl),
                                contentDescription = null,
                                modifier = Modifier.size(110.dp)
                            )
                            Text("和${charDisplayName}说句话，开始这次见面吧", color = mutedInk, fontSize = 13.sp)
                        }
                    }
                }

                items(
                    items = messages,
                    key = { it.localId ?: "seq_${it.seq}" }
                ) { msg ->
                    val isUser = msg.role == "user"
                    MeetMessageBubble(
                        message = msg,
                        isUser = isUser,
                        avatarRes = if (isUser) 0 else charAvatarRes,
                        bubbleBg = if (isUser) userBubbleBg else assistantBubbleBg,
                        primaryInk = primaryInk,
                        mutedInk = mutedInk,
                        accent = accentColor,
                        onRetry = if (msg.status == "failed") {
                            { sendOrRetry(msg.content, retryLocalId = msg.localId) }
                        } else null
                    )
                }

                if (status?.typing == true) {
                    item(key = "typing_row") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(start = 4.dp)
                        ) {
                            Image(
                                painter = painterResource(charAvatarRes),
                                contentDescription = charDisplayName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = assistantBubbleBg
                            ) {
                                Text(
                                    text = "${charDisplayName}正在想怎么回你…",
                                    color = mutedInk,
                                    fontSize = 12.sp,
                                    fontStyle = FontStyle.Italic,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Bottom composer bar
            Surface(
                color = topBarBg,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = {
                            Text(
                                text = "和${charDisplayName}说点什么…",
                                color = mutedInk,
                                fontSize = 13.sp
                            )
                        },
                        maxLines = 4,
                        shape = RoundedCornerShape(18.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = primaryInk,
                            unfocusedTextColor = primaryInk,
                            focusedBorderColor = accentColor,
                            unfocusedBorderColor = mutedInk.copy(alpha = 0.32f),
                            focusedContainerColor = assistantBubbleBg.copy(alpha = 0.7f),
                            unfocusedContainerColor = assistantBubbleBg.copy(alpha = 0.55f)
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        onClick = { sendOrRetry(inputText) },
                        shape = CircleShape,
                        color = if (inputText.isNotBlank()) accentColor else mutedInk.copy(alpha = 0.35f),
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Send,
                                contentDescription = "发送",
                                tint = Color.White,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MeetMessageBubble(
    message: MeetMessage,
    isUser: Boolean,
    avatarRes: Int,
    bubbleBg: Color,
    primaryInk: Color,
    mutedInk: Color,
    accent: Color,
    onRetry: (() -> Unit)?
) {
    val timeText = remember(message.createdAt) {
        if (message.createdAt > 0.0) {
            SimpleDateFormat("HH:mm", Locale.CHINA).format(Date((message.createdAt * 1000).toLong()))
        } else ""
    }

    // Parse parenthetical narration `（...）` / `(...)` in softer italic style vs dialogue in primary ink
    val styledContent = remember(message.content, primaryInk, mutedInk) {
        buildAnnotatedString {
            val regex = Regex("（[^）]*）|\\([^)]*\\)")
            var cursor = 0
            for (m in regex.findAll(message.content)) {
                if (m.range.first > cursor) {
                    withStyle(SpanStyle(color = primaryInk)) {
                        append(message.content.substring(cursor, m.range.first))
                    }
                }
                withStyle(SpanStyle(color = mutedInk, fontStyle = FontStyle.Italic)) {
                    append(m.value)
                }
                cursor = m.range.last + 1
            }
            if (cursor < message.content.length) {
                withStyle(SpanStyle(color = primaryInk)) {
                    append(message.content.substring(cursor))
                }
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top
    ) {
        if (!isUser) {
            Image(
                painter = painterResource(avatarRes),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(11.dp))
            )
            Spacer(Modifier.width(8.dp))
        }

        Column(
            modifier = Modifier.widthIn(max = 285.dp),
            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            if (message.scene.isNotBlank() && !isUser) {
                Text(
                    text = "· ${message.scene}",
                    color = accent.copy(alpha = 0.85f),
                    fontSize = 10.sp
                )
            }
            Surface(
                shape = RoundedCornerShape(
                    topStart = if (isUser) 18.dp else 6.dp,
                    topEnd = if (isUser) 6.dp else 18.dp,
                    bottomStart = 18.dp,
                    bottomEnd = 18.dp
                ),
                color = bubbleBg,
                border = if (message.status == "failed") {
                    BorderStroke(1.dp, AccentCrimson)
                } else {
                    BorderStroke(0.6.dp, mutedInk.copy(alpha = 0.16f))
                }
            ) {
                Text(
                    text = styledContent,
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp)
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (timeText.isNotBlank()) {
                    Text(timeText, color = mutedInk.copy(alpha = 0.75f), fontSize = 10.sp)
                }
                if (message.status == "pending" && message.isLocalOptimistic) {
                    Text("发送中…", color = mutedInk, fontSize = 10.sp)
                }
                if (onRetry != null) {
                    Text(
                        text = "发送失败 · 点此重试",
                        color = AccentCrimson,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { onRetry() }
                    )
                }
            }
        }

        if (isUser) {
            Spacer(Modifier.width(8.dp))
            Surface(
                shape = RoundedCornerShape(11.dp),
                color = accent.copy(alpha = 0.18f),
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
