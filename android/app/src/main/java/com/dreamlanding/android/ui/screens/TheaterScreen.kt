package com.dreamlanding.android.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dreamlanding.android.R
import com.dreamlanding.android.data.*
import com.dreamlanding.android.ui.theme.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@Composable
fun TheaterScreen(
    config: ConfigStore,
    roleplayApi: RoleplayApiClient,
    onBackHome: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var sessions by remember { mutableStateOf(roleplayApi.loadCachedSessions()) }
    var activeDetail by remember { mutableStateOf<RoleplaySessionDetail?>(null) }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }
    var showCreateDialog by remember { mutableStateOf(false) }

    BackHandler(enabled = activeDetail != null) {
        activeDetail = null
    }

    fun reloadSessions() {
        scope.launch {
            loading = true
            errorMsg = ""
            try {
                sessions = roleplayApi.listSessions()
            } catch (e: Exception) {
                errorMsg = e.message ?: "无法连接小剧场服务"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        reloadSessions()
    }

    // Active stage view when a script is opened
    activeDetail?.let { detail ->
        TheaterStageView(
            initialDetail = detail,
            config = config,
            roleplayApi = roleplayApi,
            onBackToList = {
                activeDetail = null
                reloadSessions()
            }
        )
        return
    }

    if (showCreateDialog) {
        ScriptEditorDialog(
            dialogTitle = "新建小剧场剧本",
            confirmLabel = "生成并开演",
            initialTitle = "",
            initialCanon = RoleplayCanon(charName = "秦彻", userName = config.userName.ifBlank { "你" }),
            showTitleField = true,
            onDismiss = { showCreateDialog = false },
            onConfirm = { title, canon ->
                showCreateDialog = false
                scope.launch {
                    loading = true
                    errorMsg = ""
                    try {
                        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                        val rand = UUID.randomUUID().toString().take(4).lowercase()
                        val slug = "story_$stamp"
                        val sid = "s_$rand"
                        val created = roleplayApi.createSession(slug, sid, title, canon)
                        sessions = roleplayApi.listSessions()
                        activeDetail = created
                    } catch (e: Exception) {
                        errorMsg = e.message ?: "创建剧本失败"
                    } finally {
                        loading = false
                    }
                }
            }
        )
    }

    // Theater Bookshelf (preserves all old scripts + "+ 新建剧场" button)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgObsidian)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = onBackHome, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "返回首页", tint = TextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("小剧场", color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text("独立剧目书架 · 与正史日常完全隔离", color = TextMuted, fontSize = 11.sp)
            }
            Button(
                onClick = { showCreateDialog = true },
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AccentCrimsonDark),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("新建剧本", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        if (errorMsg.isNotBlank()) {
            PastelStripedCard(
                baseColor = PastelWarmGold,
                stripeColor = PastelWarmGoldStripe,
                cornerRadius = 14.dp
            ) {
                Text(errorMsg, color = TextPrimary, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
            }
        }

        if (loading && sessions.isEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = AccentCrimson)
            }
        } else if (sessions.isEmpty()) {
            PastelStripedCard(
                baseColor = PastelRose,
                stripeColor = PastelRoseStripe,
                cornerRadius = 22.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Image(
                        painter = painterResource(R.drawable.chibi_vinyl),
                        contentDescription = null,
                        modifier = Modifier.size(92.dp)
                    )
                    Text("还没有建过小剧场剧本", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = "点右上角「新建剧本」，填上背景和开场情境就能直接开演。以后每建一个新剧本都会独立保存在这里，旧的随时能翻出来续写。",
                        color = TextMuted,
                        fontSize = 12.sp,
                        lineHeight = 19.sp
                    )
                    Button(
                        onClick = { showCreateDialog = true },
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCrimson)
                    ) {
                        Text("写第一个剧本", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(sessions, key = { "${it.slug}/${it.sessionId}" }) { item ->
                    PastelStripedCard(
                        baseColor = CardSurface,
                        stripeColor = CardSurfaceAlt,
                        cornerRadius = 18.dp,
                        onClick = {
                            scope.launch {
                                loading = true
                                errorMsg = ""
                                try {
                                    activeDetail = roleplayApi.getSession(item.slug, item.sessionId)
                                } catch (e: Exception) {
                                    errorMsg = e.message ?: "打开剧本失败"
                                } finally {
                                    loading = false
                                }
                            }
                        }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = PastelRose,
                                modifier = Modifier.size(44.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoStories,
                                        contentDescription = null,
                                        tint = AccentCrimson,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = item.title,
                                    color = TextPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = item.updatedAt.take(16).replace("T", " "),
                                    color = TextMuted,
                                    fontSize = 11.sp
                                )
                            }
                            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = TextMuted)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TheaterStageView(
    initialDetail: RoleplaySessionDetail,
    config: ConfigStore,
    roleplayApi: RoleplayApiClient,
    onBackToList: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var detail by remember { mutableStateOf(initialDetail) }
    var turns by remember { mutableStateOf(initialDetail.turns) }
    var darkMode by remember { mutableStateOf(config.meetDarkMode) }
    var inputText by remember { mutableStateOf("") }
    var showDirectorBar by remember { mutableStateOf(false) }
    var directorNote by remember { mutableStateOf("") }
    var showEditCanon by remember { mutableStateOf(false) }
    var streaming by remember { mutableStateOf(false) }
    var statusTip by remember { mutableStateOf("") }

    val listState = rememberLazyListState()
    val charAvatarRes = R.drawable.avatar_sylus
    val accent = AccentCrimson
    val bgBase = if (darkMode) Color(0xFF150E10) else BgObsidian
    val barBg = if (darkMode) Color(0xFF201417) else CardSurface
    val assistBg = if (darkMode) Color(0xFF27191C) else CardSurface
    val userBg = if (darkMode) Color(0xFF51242B) else PastelRose
    val primaryInk = if (darkMode) Color(0xFFF3ECE7) else TextPrimary
    val mutedInk = if (darkMode) Color(0xFFB3A49E) else TextMuted

    if (showEditCanon) {
        ScriptEditorDialog(
            dialogTitle = "调整当前剧本设定",
            confirmLabel = "保存设定",
            initialTitle = detail.title,
            initialCanon = detail.canon,
            showTitleField = false,
            onDismiss = { showEditCanon = false },
            onConfirm = { _, newCanon ->
                showEditCanon = false
                scope.launch {
                    try {
                        val updated = roleplayApi.updateCanon(detail.slug, detail.sessionId, newCanon)
                        detail = updated
                        statusTip = "剧本设定已更新，下一轮立即生效"
                    } catch (e: Exception) {
                        statusTip = e.message ?: "保存失败"
                    }
                }
            }
        )
    }

    fun sendTurn() {
        val text = inputText.trim()
        if (text.isEmpty() || streaming) return
        val dir = directorNote.trim()
        inputText = ""
        directorNote = ""
        showDirectorBar = false
        statusTip = ""

        val uTurn = RoleplayTurn(id = "u_${UUID.randomUUID()}", role = "user", content = text)
        val aId = "a_${UUID.randomUUID()}"
        val aTurn = RoleplayTurn(id = aId, role = "assistant", content = "", isStreaming = true)
        turns = turns + uTurn + aTurn
        streaming = true

        scope.launch {
            listState.animateScrollToItem(turns.lastIndex.coerceAtLeast(0))
            try {
                val finalReply = roleplayApi.streamChat(
                    model = detail.model,
                    userText = text,
                    directorNote = dir
                ) { partial ->
                    turns = turns.map { if (it.id == aId) it.copy(content = partial) else it }
                }
                turns = turns.map {
                    if (it.id == aId) it.copy(content = finalReply, isStreaming = false) else it
                }
                listState.animateScrollToItem(turns.lastIndex.coerceAtLeast(0))
            } catch (e: Exception) {
                turns = turns.filterNot { it.id == aId }
                inputText = text // Restore draft so nothing is lost
                statusTip = e.message ?: "生成失败，已把原话退回输入框"
            } finally {
                streaming = false
            }
        }
    }

    fun undoTurn() {
        if (streaming) return
        scope.launch {
            try {
                roleplayApi.undoLastTurn(detail.slug, detail.sessionId)
                val refreshed = roleplayApi.getSession(detail.slug, detail.sessionId)
                detail = refreshed
                turns = refreshed.turns
                statusTip = "已撤回上一轮"
            } catch (e: Exception) {
                statusTip = e.message ?: "撤回失败"
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bgBase)
    ) {
        // Stage top bar
        Surface(color = barBg, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(onClick = onBackToList, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "返回剧目列表", tint = primaryInk)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = detail.title,
                        color = primaryInk,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${detail.canon.charName} × ${detail.canon.userName} · 独立剧场",
                        color = AccentAmber,
                        fontSize = 11.sp
                    )
                }
                Surface(
                    onClick = { showEditCanon = true },
                    shape = RoundedCornerShape(999.dp),
                    color = accent.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
                ) {
                    Text(
                        text = "改剧本",
                        color = primaryInk,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
                IconButton(onClick = { undoTurn() }, enabled = !streaming, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Undo, contentDescription = "撤回上一轮", tint = mutedInk, modifier = Modifier.size(18.dp))
                }
                IconButton(
                    onClick = {
                        darkMode = !darkMode
                        config.meetDarkMode = darkMode
                    },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = if (darkMode) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                        contentDescription = "切换主题",
                        tint = mutedInk,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (statusTip.isNotBlank()) {
            Surface(color = AccentAmber.copy(alpha = 0.18f), modifier = Modifier.fillMaxWidth()) {
                Text(statusTip, color = primaryInk, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Script summary card at top of stage
            if (detail.canon.worldSetting.isNotBlank() || detail.canon.story.isNotBlank()) {
                item(key = "canon_banner") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = assistBg,
                        border = BorderStroke(1.dp, AccentAmber.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("✦ 当前剧本设定", color = AccentAmber, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            if (detail.canon.worldSetting.isNotBlank()) {
                                Text("背景：${detail.canon.worldSetting}", color = mutedInk, fontSize = 12.sp, lineHeight = 18.sp)
                            }
                            if (detail.canon.story.isNotBlank()) {
                                Text("大纲：${detail.canon.story}", color = primaryInk.copy(alpha = 0.9f), fontSize = 12.sp, lineHeight = 18.sp)
                            }
                        }
                    }
                }
            }

            items(turns, key = { it.id }) { turn ->
                val isUser = turn.role == "user"
                val styled = remember(turn.content, primaryInk, mutedInk) {
                    buildAnnotatedString {
                        val regex = Regex("（[^）]*）|\\([^)]*\\)")
                        var cursor = 0
                        for (m in regex.findAll(turn.content)) {
                            if (m.range.first > cursor) {
                                withStyle(SpanStyle(color = primaryInk)) {
                                    append(turn.content.substring(cursor, m.range.first))
                                }
                            }
                            withStyle(SpanStyle(color = mutedInk, fontStyle = FontStyle.Italic)) {
                                append(m.value)
                            }
                            cursor = m.range.last + 1
                        }
                        if (cursor < turn.content.length) {
                            withStyle(SpanStyle(color = primaryInk)) {
                                append(turn.content.substring(cursor))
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
                            painter = painterResource(charAvatarRes),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(36.dp).clip(RoundedCornerShape(10.dp))
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (isUser) userBg else assistBg,
                        border = BorderStroke(0.6.dp, mutedInk.copy(alpha = 0.16f)),
                        modifier = Modifier.widthIn(max = 286.dp)
                    ) {
                        Text(
                            text = if (turn.content.isBlank() && turn.isStreaming) buildAnnotatedString {
                                withStyle(SpanStyle(color = mutedInk, fontStyle = FontStyle.Italic)) { append("正在入戏…") }
                            } else styled,
                            fontSize = 14.sp,
                            lineHeight = 22.sp,
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp)
                        )
                    }
                    if (isUser) {
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = accent.copy(alpha = 0.18f),
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Person, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        // Bottom composer + collapsible Director Note bar
        Surface(color = barBg, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AnimatedVisibility(visible = showDirectorBar) {
                    OutlinedTextField(
                        value = directorNote,
                        onValueChange = { directorNote = it },
                        placeholder = { Text("本轮导演提示（可选，仅本轮生效）…", color = mutedInk, fontSize = 12.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = primaryInk,
                            unfocusedTextColor = primaryInk,
                            focusedBorderColor = AccentAmber,
                            unfocusedBorderColor = mutedInk.copy(alpha = 0.3f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = { showDirectorBar = !showDirectorBar },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MovieFilter,
                            contentDescription = "导演提示",
                            tint = if (showDirectorBar || directorNote.isNotBlank()) AccentAmber else mutedInk
                        )
                    }
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = { Text("写下你的台词或动作…", color = mutedInk, fontSize = 13.sp) },
                        maxLines = 4,
                        shape = RoundedCornerShape(18.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = primaryInk,
                            unfocusedTextColor = primaryInk,
                            focusedBorderColor = accent,
                            unfocusedBorderColor = mutedInk.copy(alpha = 0.32f)
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        onClick = { sendTurn() },
                        shape = CircleShape,
                        color = if (inputText.isNotBlank() && !streaming) accent else mutedInk.copy(alpha = 0.35f),
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Send, contentDescription = "发送", tint = Color.White, modifier = Modifier.size(19.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScriptEditorDialog(
    dialogTitle: String,
    confirmLabel: String,
    initialTitle: String,
    initialCanon: RoleplayCanon,
    showTitleField: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String, RoleplayCanon) -> Unit
) {
    var title by remember { mutableStateOf(initialTitle) }
    var charName by remember { mutableStateOf(initialCanon.charName) }
    var userName by remember { mutableStateOf(initialCanon.userName) }
    var worldSetting by remember { mutableStateOf(initialCanon.worldSetting) }
    var story by remember { mutableStateOf(initialCanon.story) }
    var persona by remember { mutableStateOf(initialCanon.roleplayPersona) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardSurface,
        title = { Text(dialogTitle, color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (showTitleField) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("剧目名称（如：雨夜拍卖行）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = AccentCrimsonDark
                    ) {
                        Text(
                            text = "秦彻",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }
                OutlinedTextField(
                    value = worldSetting,
                    onValueChange = { worldSetting = it },
                    label = { Text("世界观 / 场景背景") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = story,
                    onValueChange = { story = it },
                    label = { Text("剧本大纲 / 开场情境") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = persona,
                    onValueChange = { persona = it },
                    label = { Text("角色身份/性格侧重（可选）") },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        title.trim().ifBlank { "未命名剧场" },
                        RoleplayCanon(
                            charName = charName,
                            userName = userName,
                            worldSetting = worldSetting,
                            story = story,
                            roleplayPersona = persona
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = AccentCrimsonDark)
            ) {
                Text(confirmLabel, color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = TextMuted)
            }
        }
    )
}
