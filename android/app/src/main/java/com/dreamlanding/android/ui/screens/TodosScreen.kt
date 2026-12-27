package com.dreamlanding.android.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dreamlanding.android.data.ConfigStore
import com.dreamlanding.android.data.DreamApiClient
import com.dreamlanding.android.data.TodoItem
import com.dreamlanding.android.ui.theme.*
import com.dreamlanding.android.widget.DreamWidgetProvider
import kotlinx.coroutines.launch

private data class ParsedTodoText(
    val tag: String?,
    val body: String
)

private val tagPrefixRegex = Regex("^\\[([^\\]]{1,8})]\\s*")
private val xmlTitleRegex = Regex("<title>([^<]+)</title>")

private fun parseTodoText(raw: String): ParsedTodoText {
    val trimmed = raw.trim()
    val tagMatch = tagPrefixRegex.find(trimmed)
    val tag = tagMatch?.groupValues?.get(1)?.trim()
    var body = if (tagMatch != null) trimmed.removePrefix(tagMatch.value).trim() else trimmed

    if (body.startsWith("<?xml") || body.contains("<msg>")) {
        val title = xmlTitleRegex.find(body)?.groupValues?.get(1)?.trim()
        body = if (!title.isNullOrBlank()) "转发内容：$title" else "（转发的聊天/文件消息）"
    }
    return ParsedTodoText(tag = tag, body = body.ifBlank { trimmed })
}

private fun tagColor(tag: String?): Pair<Color, Color> = when (tag) {
    "郎悦", "朗悦", "工作" -> Color(0xFF3A6A90) to Color(0xFFE6EFF7)
    "个人" -> AccentCrimson to PastelRose
    "学习" -> Color(0xFF8C6239) to PastelWarmGold
    else -> TextMuted to CardSurfaceAlt
}

@Composable
fun TodosScreen(config: ConfigStore, api: DreamApiClient) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<TodoItem>>(emptyList()) }
    var newTitle by remember { mutableStateOf("") }
    var statusMsg by remember { mutableStateOf("") }
    var showDone by remember { mutableStateOf(false) }
    var expandedIds by remember { mutableStateOf<Set<Int>>(emptySet()) }

    fun load() {
        if (!config.isConfigured()) return
        scope.launch {
            try {
                items = api.fetchTodos()
                api.fetchSummary()
                DreamWidgetProvider.refreshAll(context)
            } catch (e: Exception) {
                statusMsg = e.message ?: "加载失败"
            }
        }
    }

    LaunchedEffect(Unit) { load() }

    val pendingItems = items.filter { !it.done }
    val doneItems = items.filter { it.done }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgObsidian)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header matching HomeScreen sketchbook style
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("小待办", color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = if (pendingItems.isNotEmpty()) "还有 ${pendingItems.size} 件待处理 · 点卡片展开全文" else "全部清完啦，轻松一点",
                    color = TextMuted,
                    fontSize = 12.sp
                )
            }
            Surface(
                onClick = { load() },
                shape = CircleShape,
                color = CardSurface,
                border = androidx.compose.foundation.BorderStroke(1.dp, DividerSubtle),
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = TextPrimary, modifier = Modifier.size(19.dp))
                }
            }
        }

        // Clean pill-style input bar
        PastelStripedCard(
            baseColor = CardSurface,
            stripeColor = CardSurfaceAlt.copy(alpha = 0.35f),
            cornerRadius = 18.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = newTitle,
                    onValueChange = { newTitle = it },
                    placeholder = { Text("记一条新待办…", color = TextMuted, fontSize = 14.sp) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        val t = newTitle.trim()
                        if (t.isBlank()) return@Button
                        scope.launch {
                            try {
                                api.addTodo(t)
                                newTitle = ""
                                load()
                            } catch (e: Exception) {
                                statusMsg = e.message ?: "添加失败"
                            }
                        }
                    },
                    shape = RoundedCornerShape(999.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentCrimsonDark)
                ) {
                    Text("记下", fontSize = 13.sp, color = Color.White)
                }
            }
        }

        if (statusMsg.isNotBlank()) {
            Text(statusMsg, color = AccentCrimson, fontSize = 12.sp)
        }

        if (items.isEmpty()) {
            PastelStripedCard(baseColor = PastelRose, stripeColor = PastelRoseStripe) {
                Text(
                    "今天还没有待办，轻松点挺好。",
                    color = TextMuted,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(20.dp)
                )
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(pendingItems, key = { it.id }) { item ->
                    TodoSketchCard(
                        item = item,
                        expanded = item.id in expandedIds,
                        onToggleExpand = {
                            expandedIds = if (item.id in expandedIds) expandedIds - item.id else expandedIds + item.id
                        },
                        onToggleDone = { checked ->
                            scope.launch {
                                try {
                                    api.toggleTodo(item.id, checked)
                                    load()
                                } catch (e: Exception) {
                                    statusMsg = e.message ?: "更新失败"
                                }
                            }
                        },
                        onDelete = {
                            scope.launch {
                                try {
                                    api.deleteTodo(item.id)
                                    load()
                                } catch (e: Exception) {
                                    statusMsg = e.message ?: "删除失败"
                                }
                            }
                        }
                    )
                }

                if (doneItems.isNotEmpty()) {
                    item(key = "done_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showDone = !showDone }
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "已完成 (${doneItems.size})",
                                color = TextMuted,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = if (showDone) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    if (showDone) {
                        items(doneItems, key = { it.id }) { item ->
                            TodoSketchCard(
                                item = item,
                                expanded = item.id in expandedIds,
                                onToggleExpand = {
                                    expandedIds = if (item.id in expandedIds) expandedIds - item.id else expandedIds + item.id
                                },
                                onToggleDone = { checked ->
                                    scope.launch {
                                        try {
                                            api.toggleTodo(item.id, checked)
                                            load()
                                        } catch (e: Exception) {
                                            statusMsg = e.message ?: "更新失败"
                                        }
                                    }
                                },
                                onDelete = {
                                    scope.launch {
                                        try {
                                            api.deleteTodo(item.id)
                                            load()
                                        } catch (e: Exception) {
                                            statusMsg = e.message ?: "删除失败"
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TodoSketchCard(
    item: TodoItem,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onToggleDone: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    val parsed = remember(item.title) { parseTodoText(item.title) }
    val (fgTag, bgTag) = tagColor(parsed.tag)

    PastelStripedCard(
        baseColor = if (item.done) CardSurface.copy(alpha = 0.72f) else CardSurface,
        stripeColor = if (item.done) Color.Transparent else PastelRoseStripe.copy(alpha = 0.25f),
        borderColor = if (item.done) DividerSubtle.copy(alpha = 0.6f) else Color(0x1E2B2224),
        cornerRadius = 18.dp,
        onClick = onToggleExpand
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.Top
        ) {
            // Custom soft round checkbox
            Surface(
                onClick = { onToggleDone(!item.done) },
                shape = CircleShape,
                color = if (item.done) AccentCrimson else Color.Transparent,
                border = androidx.compose.foundation.BorderStroke(
                    width = 1.6.dp,
                    color = if (item.done) AccentCrimson else AccentCrimson.copy(alpha = 0.5f)
                ),
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(22.dp)
            ) {
                if (item.done) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.Check,
                            contentDescription = "已完成",
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = parsed.body,
                    color = if (item.done) TextMuted else TextPrimary,
                    textDecoration = if (item.done) TextDecoration.LineThrough else TextDecoration.None,
                    fontSize = 14.5.sp,
                    lineHeight = 22.sp,
                    fontWeight = if (item.done) FontWeight.Normal else FontWeight.Medium,
                    maxLines = if (expanded) 12 else 2,
                    overflow = TextOverflow.Ellipsis
                )

                val showMetaRow = !parsed.tag.isNullOrBlank() || item.dueDate.isNotBlank()
                AnimatedVisibility(visible = showMetaRow) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (!parsed.tag.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = bgTag
                            ) {
                                Text(
                                    text = parsed.tag,
                                    color = fgTag,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (item.dueDate.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = PastelWarmGold
                            ) {
                                Text(
                                    text = "截止 ${item.dueDate}",
                                    color = Color(0xFF8C6239),
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }

            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = "删除",
                    tint = TextMuted.copy(alpha = 0.7f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
