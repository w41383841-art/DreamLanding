package com.dreamlanding.android.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dreamlanding.android.R
import com.dreamlanding.android.data.*
import com.dreamlanding.android.ui.theme.*
import kotlinx.coroutines.launch

private val SECTION_ORDER = listOf("diary", "books", "reading", "voyage", "notes", "album", "schedule", "share")

private fun displaySectionName(id: String, fallback: String): String = when (id) {
    "diary" -> "日记"
    "books" -> "书架"
    "reading" -> "共读"
    "voyage" -> "夜航"
    "notes" -> "随笔"
    "album" -> "相册"
    "schedule" -> "日程"
    "share" -> "分享"
    else -> fallback.ifBlank { id }
}

private fun formatMonthHeading(raw: String): String {
    val m = Regex("^(\\d{4})-(\\d{2})$").find(raw) ?: return raw.ifBlank { "归档" }
    val year = m.groupValues[1]
    val month = m.groupValues[2].toIntOrNull() ?: return raw
    return "${year} 年 ${month} 月"
}

/**
 * Unified Study palette matching our original 7843 homeland web aesthetic:
 * - Dark mode (default, matching 7843): Qin Che deep wine `#140D0E` / `#1F1516` + `#C7515A`;
 *   Caleb deep indigo `#0F161E` / `#18222E` + `#E0843C`.
 * - Warm paper mode (one-tap toggle): Guichu warm linen `#F6F2EA` / `#FFFDF9`.
 */
private data class StudyThemeColors(
    val bg: Color,
    val card: Color,
    val cardElevated: Color,
    val accent: Color,
    val gold: Color,
    val ink: Color,
    val muted: Color,
    val line: Color,
    val bookSpineStart: Color,
    val bookSpineEnd: Color
)

private fun studyColors(isCaleb: Boolean, dark: Boolean): StudyThemeColors {
    return if (dark) {
        if (isCaleb) {
            StudyThemeColors(
                bg = Color(0xFF0F161E),
                card = Color(0xFF18222E),
                cardElevated = Color(0xFF1F2B3A),
                accent = Color(0xFFE0843C),
                gold = Color(0xFFD7A86E),
                ink = Color(0xFFEDF2F7),
                muted = Color(0xFF93A3B5),
                line = Color(0x16FFFFFF),
                bookSpineStart = Color(0xFF223346),
                bookSpineEnd = Color(0xFF16212E)
            )
        } else {
            StudyThemeColors(
                bg = Color(0xFF140D0E),
                card = Color(0xFF1F1516),
                cardElevated = Color(0xFF281A1C),
                accent = Color(0xFFC7515A),
                gold = Color(0xFFC9A270),
                ink = Color(0xFFF4EBE4),
                muted = Color(0xFFA6988E),
                line = Color(0x16FFFFFF),
                bookSpineStart = Color(0xFF331C20),
                bookSpineEnd = Color(0xFF1D1214)
            )
        }
    } else {
        if (isCaleb) {
            StudyThemeColors(
                bg = BgObsidian,
                card = CardSurface,
                cardElevated = PastelSkyBlue,
                accent = CalebOrange,
                gold = CalebBlueSoft,
                ink = TextPrimary,
                muted = TextMuted,
                line = DividerSubtle,
                bookSpineStart = PastelSkyBlue,
                bookSpineEnd = PastelApricot
            )
        } else {
            StudyThemeColors(
                bg = BgObsidian,
                card = CardSurface,
                cardElevated = PastelRose,
                accent = AccentCrimson,
                gold = AccentAmber,
                ink = TextPrimary,
                muted = TextMuted,
                line = DividerSubtle,
                bookSpineStart = PastelRose,
                bookSpineEnd = PastelWarmGold
            )
        }
    }
}

@Composable
fun StudyScreen(
    config: ConfigStore,
    homelandApi: HomelandApiClient,
    imageCache: HomelandImageCache,
    initialCharId: String? = null,
    initialSection: String? = null,
    onBackHome: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val activeCharId = "qinche"
    // Default to our original 7843 dark aesthetic (persisted with meetDarkMode / toggleable)
    var darkMode by remember { mutableStateOf(config.studyDarkMode || config.meetDarkMode) }
    var sections by remember(activeCharId) { mutableStateOf(homelandApi.loadCachedLibrary(activeCharId)) }
    var albumPhotos by remember(activeCharId) { mutableStateOf(homelandApi.loadCachedAlbum(activeCharId)) }
    var activeTabId by remember { mutableStateOf(initialSection ?: "diary") }
    var searchQuery by remember { mutableStateOf("") }
    var searchHits by remember { mutableStateOf<List<LibrarySearchHit>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var showSearchBar by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }

    var openArticle by remember { mutableStateOf<LibraryArticle?>(null) }
    var openArticleLoading by remember { mutableStateOf(false) }
    var previewPhoto by remember { mutableStateOf<AlbumPhoto?>(null) }

    val isCaleb = false
    val colors = remember(darkMode) { studyColors(false, darkMode) }

    BackHandler(enabled = openArticle != null || previewPhoto != null || showSearchBar) {
        when {
            previewPhoto != null -> previewPhoto = null
            openArticle != null -> openArticle = null
            showSearchBar -> {
                showSearchBar = false
                searchQuery = ""
                searchHits = emptyList()
            }
        }
    }

    LaunchedEffect(activeCharId) {
        loading = true
        errorMsg = ""
        try {
            sections = homelandApi.fetchLibrary(activeCharId)
            albumPhotos = homelandApi.fetchAlbum(activeCharId)
        } catch (e: Exception) {
            errorMsg = e.message ?: "连接 7843 书房失败，当前展示本地缓存"
        } finally {
            loading = false
        }
    }

    fun openFile(sectionId: String, rel: String, fallbackTitle: String) {
        val cached = homelandApi.loadCachedArticle(activeCharId, sectionId, rel)
        if (cached != null) {
            openArticle = cached
        }
        scope.launch {
            openArticleLoading = true
            try {
                openArticle = homelandApi.fetchLibraryFile(activeCharId, sectionId, rel)
            } catch (e: Exception) {
                if (cached == null) {
                    errorMsg = e.message ?: "无法加载《$fallbackTitle》"
                }
            } finally {
                openArticleLoading = false
            }
        }
    }

    openArticle?.let { article ->
        StudyArticleReader(
            article = article,
            config = config,
            isCaleb = isCaleb,
            darkOuter = darkMode,
            colors = colors,
            loading = openArticleLoading,
            onClose = { openArticle = null }
        )
        return
    }

    previewPhoto?.let { photo ->
        AlbumLightboxDialog(
            photo = photo,
            homelandApi = homelandApi,
            imageCache = imageCache,
            onDismiss = { previewPhoto = null }
        )
    }

    val orderedTabs = remember(sections, albumPhotos) {
        val secMap = sections.associateBy { it.id }
        val ids = buildList {
            SECTION_ORDER.forEach { id ->
                if (id == "album" || secMap.containsKey(id)) add(id)
            }
            sections.forEach { s -> if (s.id !in this) add(s.id) }
        }
        ids.map { id ->
            val sec = secMap[id]
            val count = if (id == "album") albumPhotos.size else (sec?.count ?: 0)
            Triple(id, displaySectionName(id, sec?.name ?: id), count)
        }
    }

    LaunchedEffect(orderedTabs) {
        if (orderedTabs.isNotEmpty() && orderedTabs.none { it.first == activeTabId }) {
            activeTabId = orderedTabs.first().first
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        // Clean 7843-style header bar
        Surface(
            color = colors.card.copy(alpha = 0.94f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(onClick = onBackHome, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回首页", tint = colors.ink)
                    }
                    Text(
                        text = "秦彻 · 书房",
                        color = colors.ink,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.weight(1f))
                    IconButton(
                        onClick = {
                            showSearchBar = !showSearchBar
                            if (!showSearchBar) {
                                searchQuery = ""
                                searchHits = emptyList()
                            }
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = if (showSearchBar) Icons.Rounded.Close else Icons.Rounded.Search,
                            contentDescription = "搜索",
                            tint = if (showSearchBar) colors.accent else colors.muted,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            darkMode = !darkMode
                            config.studyDarkMode = darkMode
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = if (darkMode) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                            contentDescription = "切换暗夜/暖纸",
                            tint = colors.muted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // Collapsible search bar
                AnimatedVisibility(visible = showSearchBar) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { q ->
                            searchQuery = q
                            if (q.trim().isEmpty()) searchHits = emptyList()
                        },
                        placeholder = { Text("搜日记、书架、夜航关键字…", color = colors.muted, fontSize = 13.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        trailingIcon = {
                            if (searchQuery.isNotBlank()) {
                                TextButton(onClick = {
                                    scope.launch {
                                        isSearching = true
                                        try {
                                            searchHits = homelandApi.searchLibrary(activeCharId, searchQuery.trim())
                                        } catch (e: Exception) {
                                            errorMsg = e.message ?: "搜索失败"
                                        } finally {
                                            isSearching = false
                                        }
                                    }
                                }) {
                                    Text("搜索", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = colors.ink,
                            unfocusedTextColor = colors.ink,
                            focusedContainerColor = colors.bg.copy(alpha = 0.7f),
                            unfocusedContainerColor = colors.bg.copy(alpha = 0.5f),
                            focusedBorderColor = colors.accent,
                            unfocusedBorderColor = colors.line
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Subtle 7843-style horizontal section tabs
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    orderedTabs.forEach { (id, label, count) ->
                        val selected = activeTabId == id
                        Surface(
                            onClick = {
                                activeTabId = id
                                searchHits = emptyList()
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) colors.accent.copy(alpha = if (darkMode) 0.22f else 0.14f) else Color.Transparent,
                            border = if (selected) BorderStroke(1.dp, colors.accent.copy(alpha = 0.45f)) else null
                        ) {
                            Text(
                                text = if (count > 0) "$label $count" else label,
                                color = if (selected) (if (darkMode) colors.ink else colors.accent) else colors.muted,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = colors.line)

        if (errorMsg.isNotBlank()) {
            Text(
                text = errorMsg,
                color = colors.gold,
                fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
            )
        }

        // Search results view
        if (searchHits.isNotEmpty() || isSearching) {
            if (isSearching) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.accent, modifier = Modifier.size(26.dp))
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    items(searchHits) { hit ->
                        Surface(
                            onClick = { openFile(hit.sectionId, hit.rel, hit.title) },
                            shape = RoundedCornerShape(14.dp),
                            color = colors.card,
                            border = BorderStroke(1.dp, colors.line),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = displaySectionName(hit.sectionId, hit.sectionName),
                                        color = colors.accent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = hit.title,
                                        color = colors.ink,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(hit.date, color = colors.muted, fontSize = 11.sp)
                                }
                                if (hit.snippet.isNotBlank()) {
                                    Text(hit.snippet, color = colors.muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp)
                                }
                            }
                        }
                    }
                }
            }
            return
        }

        if (loading && sections.isEmpty() && albumPhotos.isEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = colors.accent)
            }
            return
        }

        // Album grouped by month (matching 7843)
        if (activeTabId == "album") {
            if (albumPhotos.isEmpty()) {
                StudyEmptyState(isCaleb = isCaleb, text = "相册里还没有照片", colors = colors)
            } else {
                val grouped = remember(albumPhotos) {
                    albumPhotos.groupBy { it.month.ifBlank { "归档" } }.entries.toList()
                }
                val expandedMonths = remember(activeCharId, grouped) {
                    mutableStateMapOf<String, Boolean>().apply {
                        grouped.forEachIndexed { idx, entry -> put(entry.key, idx == 0) }
                    }
                }
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    grouped.forEach { (month, list) ->
                        item(key = "album_m_$month") {
                            val isOpen = expandedMonths[month] == true
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = colors.card.copy(alpha = 0.72f),
                                border = BorderStroke(1.dp, colors.line),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { expandedMonths[month] = !isOpen }
                                            .padding(horizontal = 14.dp, vertical = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = formatMonthHeading(month),
                                            color = colors.ink,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text("${list.size} 张", color = colors.muted, fontSize = 11.sp)
                                        Spacer(Modifier.width(4.dp))
                                        Icon(
                                            imageVector = if (isOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                            contentDescription = null,
                                            tint = colors.muted,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    AnimatedVisibility(visible = isOpen) {
                                        Column(
                                            modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            list.chunked(3).forEach { rowPhotos ->
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    rowPhotos.forEach { photo ->
                                                        Box(modifier = Modifier.weight(1f)) {
                                                            AlbumGridTile(
                                                                photo = photo,
                                                                homelandApi = homelandApi,
                                                                imageCache = imageCache,
                                                                onClick = { previewPhoto = photo }
                                                            )
                                                        }
                                                    }
                                                    repeat(3 - rowPhotos.size) {
                                                        Spacer(Modifier.weight(1f))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            return
        }

        // Library Section Content
        val currentSec = sections.firstOrNull { it.id == activeTabId }
        val files = currentSec?.files.orEmpty()
        val lastRel = config.getLastStudyRel(activeCharId, activeTabId)

        if (files.isEmpty()) {
            StudyEmptyState(isCaleb = isCaleb, text = "这个分区暂时还没有内容", colors = colors)
        } else if (activeTabId == "books" || activeTabId == "reading") {
            // Refined unified-palette collector book cards (no jarring rainbow gradients!)
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(14.dp)
            ) {
                items(files, key = { "${it.sectionId}:${it.rel}" }) { item ->
                    val isLastRead = item.rel == lastRel
                    Surface(
                        onClick = { openFile(item.sectionId, item.rel, item.title) },
                        shape = RoundedCornerShape(16.dp),
                        color = colors.card,
                        border = BorderStroke(
                            width = if (isLastRead) 1.2.dp else 1.dp,
                            color = if (isLastRead) colors.accent.copy(alpha = 0.65f) else colors.line
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            // Book cover in our signature deep wine / indigo / warm-linen harmony
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(114.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Brush.linearGradient(listOf(colors.bookSpineStart, colors.bookSpineEnd)))
                            ) {
                                // Subtle left spine binding line
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .width(5.dp)
                                        .background(colors.accent.copy(alpha = 0.55f))
                                )
                                // Watermark first character
                                Text(
                                    text = item.title.take(1).ifBlank { "书" },
                                    color = colors.gold.copy(alpha = if (darkMode) 0.16f else 0.22f),
                                    fontSize = 46.sp,
                                    fontFamily = FontFamily.Serif,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(end = 10.dp, bottom = 4.dp)
                                )
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 10.dp),
                                    verticalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = item.title,
                                        color = colors.ink,
                                        fontSize = 14.sp,
                                        fontFamily = FontFamily.Serif,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                        lineHeight = 20.sp
                                    )
                                    if (isLastRead) {
                                        Surface(
                                            shape = RoundedCornerShape(999.dp),
                                            color = colors.accent.copy(alpha = 0.22f),
                                            border = BorderStroke(0.8.dp, colors.accent.copy(alpha = 0.55f))
                                        ) {
                                            Text(
                                                text = "上次读到",
                                                color = if (darkMode) colors.ink else colors.accent,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(item.date, color = colors.muted, fontSize = 11.sp)
                                val kb = (item.size / 1024L).coerceAtLeast(1L)
                                Text("${kb}KB", color = colors.muted.copy(alpha = 0.78f), fontSize = 10.sp)
                            }
                        }
                    }
                }
            }
        } else {
            // Diary / Voyage / Schedule / Notes: grouped cleanly by Month (matching original 7843 `.lib-month`)
            val grouped = remember(files) {
                files.groupBy { it.month.ifBlank { "归档" } }.entries.toList()
            }
            val expandedMonths = remember(activeCharId, activeTabId, grouped) {
                mutableStateMapOf<String, Boolean>().apply {
                    grouped.forEachIndexed { idx, entry -> put(entry.key, idx == 0) }
                }
            }
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                grouped.forEach { (month, monthFiles) ->
                    item(key = "sec_${activeTabId}_$month") {
                        val isOpen = expandedMonths[month] == true
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = colors.card.copy(alpha = if (darkMode) 0.58f else 0.92f),
                            border = BorderStroke(1.dp, colors.line),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { expandedMonths[month] = !isOpen }
                                        .padding(horizontal = 14.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = formatMonthHeading(month),
                                        color = colors.ink,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text("${monthFiles.size} 篇", color = colors.muted, fontSize = 11.sp)
                                    Spacer(Modifier.width(4.dp))
                                    Icon(
                                        imageVector = if (isOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                        contentDescription = null,
                                        tint = colors.muted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }

                                AnimatedVisibility(visible = isOpen) {
                                    Column(
                                        modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(7.dp)
                                    ) {
                                        monthFiles.forEach { item ->
                                            val isLastRead = item.rel == lastRel
                                            Surface(
                                                onClick = { openFile(item.sectionId, item.rel, item.title) },
                                                shape = RoundedCornerShape(11.dp),
                                                color = colors.card,
                                                border = BorderStroke(
                                                    width = 1.dp,
                                                    color = if (isLastRead) colors.accent.copy(alpha = 0.5f) else colors.line
                                                ),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 13.dp, vertical = 11.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                ) {
                                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                            Text(
                                                                text = item.title,
                                                                color = colors.ink,
                                                                fontSize = 14.sp,
                                                                fontWeight = FontWeight.Medium,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier.weight(1f, fill = false)
                                                            )
                                                            if (isLastRead) {
                                                                Surface(
                                                                    shape = RoundedCornerShape(999.dp),
                                                                    color = colors.accent.copy(alpha = 0.18f)
                                                                ) {
                                                                    Text(
                                                                        text = "续读",
                                                                        color = colors.accent,
                                                                        fontSize = 10.sp,
                                                                        fontWeight = FontWeight.Bold,
                                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                                    )
                                                                }
                                                            }
                                                        }
                                                        Text(item.date, color = colors.muted, fontSize = 11.sp)
                                                    }
                                                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = colors.muted, modifier = Modifier.size(18.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class ParsedFrontmatter(
    val date: String = "",
    val weekday: String = "",
    val mood: String = "",
    val tags: List<String> = emptyList()
)

private data class TimelineEntry(
    val time: String,
    val title: String,
    val location: String = "",
    val desc: String = "",
    val monologue: String = ""
)

private sealed class MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock()
    data class Paragraph(val text: String) : MdBlock()
    data class Quote(val text: String) : MdBlock()
    data class BulletList(val items: List<String>) : MdBlock()
    data class Timeline(val entries: List<TimelineEntry>) : MdBlock()
    data object Divider : MdBlock()
}

private fun parseFrontmatterAndBody(rawMd: String): Pair<ParsedFrontmatter?, String> {
    val normalized = rawMd.replace("\r\n", "\n")
    val match = Regex("^---\\n([\\s\\S]*?)\\n---\\n?").find(normalized)
        ?: return null to normalized
    val block = match.groupValues[1]
    var date = ""
    var weekday = ""
    var mood = ""
    val tags = mutableListOf<String>()
    var inTags = false
    for (line in block.split("\n")) {
        val t = line.trim()
        if (t.isEmpty()) continue
        if (inTags && t.startsWith("- ")) {
            tags.add(t.removePrefix("- ").trim().trim('"', '\''))
            continue
        }
        inTags = false
        val kv = Regex("^([A-Za-z_]+)\\s*:\\s*(.*)$").find(t) ?: continue
        val k = kv.groupValues[1].lowercase()
        val v = kv.groupValues[2].trim()
        when (k) {
            "date" -> date = v.trim('"', '\'')
            "weekday" -> weekday = v.trim('"', '\'')
            "mood" -> mood = v.trim('"', '\'')
            "tags" -> {
                if (v.startsWith("[") && v.endsWith("]")) {
                    v.substring(1, v.length - 1).split(",")
                        .map { it.trim().trim('"', '\'') }
                        .filter { it.isNotEmpty() }
                        .forEach { tags.add(it) }
                } else if (v.isNotEmpty()) {
                    tags.add(v.trim('"', '\''))
                } else {
                    inTags = true
                }
            }
        }
    }
    var body = normalized.substring(match.range.last + 1)
    if (date.isNotBlank()) {
        val escDate = Regex.escape(date)
        body = body.replace(Regex("^\\s*#\\s*$escDate(?:\\s*[·\\-—|].*)?\\n+"), "")
    }
    val meta = if (date.isNotBlank() || mood.isNotBlank() || tags.isNotEmpty()) {
        ParsedFrontmatter(date = date, weekday = weekday, mood = mood, tags = tags)
    } else null
    return meta to body
}

private fun parseQinBulletLine(line: String): Triple<String, String, String>? {
    // Format A: - **17:10｜醒·掀帘看一眼天色**（暗点基地·卧室）
    val r0 = Regex("^- \\*\\*(\\d{1,2}:\\d{2})\\s*[｜|]\\s*([^*]+?)\\*\\*\\s*(?:[（(](.+)[）)]|[｜|]\\s*(?:地点[:：]\\s*)?(.+))?$")
    r0.find(line)?.let { m ->
        val loc = m.groupValues[3].ifBlank { m.groupValues[4] }.trim()
        return Triple(m.groupValues[1], m.groupValues[2].trim(), loc)
    }
    // Format B: - **17:10**｜活动｜地点：X
    val r1 = Regex("^- \\*\\*(\\d{1,2}:\\d{2})\\*\\*\\s*[｜|]\\s*([^｜|\\n（(]+?)(?:\\s*(?:[（(](.+)[）)]|[｜|]\\s*(?:地点[:：]\\s*)?(.+)))?$")
    r1.find(line)?.let { m ->
        val loc = m.groupValues[3].ifBlank { m.groupValues[4] }.trim()
        return Triple(m.groupValues[1], m.groupValues[2].trim(), loc)
    }
    // Format C: - **17:10　活动** ｜X or （X）
    val r2 = Regex("^- \\*\\*(\\d{1,2}:\\d{2})[\\s\\u3000]+([^*]+?)\\*\\*[\\s\\u3000]*(?:[（(](.+)[）)]|[｜|]\\s*(?:地点[:：]\\s*)?(.+))?$")
    r2.find(line)?.let { m ->
        val loc = m.groupValues[3].ifBlank { m.groupValues[4] }.trim()
        return Triple(m.groupValues[1], m.groupValues[2].trim(), loc)
    }
    return null
}

private fun parseMarkdownBlocks(body: String): List<MdBlock> {
    val lines = body.replace("\r\n", "\n").split("\n")
    val out = mutableListOf<MdBlock>()
    val bulletBuf = mutableListOf<String>()
    fun flushBullets() {
        if (bulletBuf.isNotEmpty()) {
            out.add(MdBlock.BulletList(bulletBuf.toList()))
            bulletBuf.clear()
        }
    }

    var i = 0
    while (i < lines.size) {
        val raw = lines[i]
        val t = raw.trim()
        if (t.isEmpty()) {
            flushBullets()
            i++
            continue
        }

        // 1. Markdown table -> Timeline cards (matches 7843 web)
        if (t.startsWith("|") && t.endsWith("|") && i + 1 < lines.size &&
            Regex("^\\|[\\s:|-]+\\|$").matches(lines[i + 1].trim())
        ) {
            flushBullets()
            fun splitRow(r: String): List<String> =
                r.trim().removePrefix("|").removeSuffix("|").split("|").map { it.trim() }
            val headers = splitRow(t)
            i += 2
            val entries = mutableListOf<TimelineEntry>()
            while (i < lines.size && lines[i].trim().startsWith("|") && lines[i].trim().endsWith("|")) {
                val cols = splitRow(lines[i])
                val time = cols.getOrNull(0).orEmpty()
                val title = cols.getOrNull(1).orEmpty()
                val loc = cols.getOrNull(2).orEmpty()
                val extra = cols.drop(3).filter { it.isNotBlank() }.joinToString(" · ")
                val desc = if (extra.isNotBlank() && headers.getOrNull(3)?.contains("类") != true) extra else ""
                entries.add(TimelineEntry(time = time, title = title, location = loc, desc = desc))
                i++
            }
            if (entries.isNotEmpty()) out.add(MdBlock.Timeline(entries))
            continue
        }

        // 2. Qin schedule / voyage bullet timeline (matches 7843 web)
        if (parseQinBulletLine(raw) != null) {
            flushBullets()
            val entries = mutableListOf<TimelineEntry>()
            while (i < lines.size) {
                val parsed = parseQinBulletLine(lines[i]) ?: break
                val (time, title, loc) = parsed
                val descParts = mutableListOf<String>()
                var mono = ""
                i++
                while (i < lines.size && Regex("^\\s{2,}-\\s+").containsMatchIn(lines[i])) {
                    val sub = lines[i].replaceFirst(Regex("^\\s{2,}-\\s+"), "").trim()
                    if (sub.startsWith("独白：") || sub.startsWith("独白:")) {
                        mono = sub.replaceFirst(Regex("^独白[:：]\\s*"), "")
                    } else if (sub.isNotEmpty()) {
                        descParts.add(sub)
                    }
                    i++
                }
                entries.add(
                    TimelineEntry(
                        time = time,
                        title = title,
                        location = loc,
                        desc = descParts.joinToString(" "),
                        monologue = mono
                    )
                )
            }
            if (entries.isNotEmpty()) out.add(MdBlock.Timeline(entries))
            continue
        }

        if (Regex("^---+$|^\\*\\*\\*+$").matches(t)) {
            flushBullets()
            out.add(MdBlock.Divider)
            i++
            continue
        }
        if (t.startsWith("### ")) {
            flushBullets()
            out.add(MdBlock.Heading(3, t.removePrefix("### ").trim()))
            i++
            continue
        }
        if (t.startsWith("## ")) {
            flushBullets()
            out.add(MdBlock.Heading(2, t.removePrefix("## ").trim()))
            i++
            continue
        }
        if (t.startsWith("# ")) {
            flushBullets()
            out.add(MdBlock.Heading(1, t.removePrefix("# ").trim()))
            i++
            continue
        }
        if (t.startsWith("> ")) {
            flushBullets()
            val qLines = mutableListOf<String>()
            while (i < lines.size && lines[i].trim().startsWith("> ")) {
                qLines.add(lines[i].trim().removePrefix("> ").trim())
                i++
            }
            out.add(MdBlock.Quote(qLines.joinToString("\n")))
            continue
        }
        if (Regex("^[-*]\\s+").containsMatchIn(t)) {
            bulletBuf.add(t.replaceFirst(Regex("^[-*]\\s+"), "").trim())
            i++
            continue
        }

        flushBullets()
        out.add(MdBlock.Paragraph(t))
        i++
    }
    flushBullets()
    return out
}

private fun formatInlineMarkdown(text: String, inkColor: Color, accentColor: Color): AnnotatedString {
    return buildAnnotatedString {
        val regex = Regex("\\*\\*(.+?)\\*\\*|`([^`]+)`")
        var cursor = 0
        for (m in regex.findAll(text)) {
            if (m.range.first > cursor) {
                withStyle(SpanStyle(color = inkColor)) {
                    append(text.substring(cursor, m.range.first))
                }
            }
            val bold = m.groupValues[1]
            val code = m.groupValues[2]
            if (bold.isNotEmpty()) {
                withStyle(SpanStyle(color = inkColor, fontWeight = FontWeight.Bold)) {
                    append(bold)
                }
            } else if (code.isNotEmpty()) {
                withStyle(SpanStyle(color = accentColor, fontWeight = FontWeight.Medium)) {
                    append(code)
                }
            }
            cursor = m.range.last + 1
        }
        if (cursor < text.length) {
            withStyle(SpanStyle(color = inkColor)) {
                append(text.substring(cursor))
            }
        }
    }
}

@Composable
private fun StudyArticleReader(
    article: LibraryArticle,
    config: ConfigStore,
    isCaleb: Boolean,
    darkOuter: Boolean,
    colors: StudyThemeColors,
    loading: Boolean,
    onClose: () -> Unit
) {
    var fontSizeSp by remember { mutableIntStateOf(config.studyFontSizeSp) }
    val isDiary = article.sectionId == "diary"
    val isWarmPaperDefault = isDiary || article.sectionId == "books" || article.sectionId == "reading"
    // Diary & Books/Reading default to eye-friendly pale warm parchment (`#F4ECE0` / `#F6F1E6`),
    // while Voyage / Schedule follow the dark 7843 card theme — all toggleable via top-right icon.
    var readerDark by remember(article.sectionId) { mutableStateOf(!isWarmPaperDefault && darkOuter) }
    val scrollState = rememberScrollState()

    val outerBg = if (readerDark || darkOuter) colors.bg else BgObsidian
    val paperCardBg = when {
        readerDark -> colors.card
        isCaleb -> Color(0xFFF6F3ED)
        else -> Color(0xFFF4ECE0) // 淡暖黄护眼羊皮纸
    }
    val paperInk = when {
        readerDark -> colors.ink
        isCaleb -> Color(0xFF262E38)
        else -> Color(0xFF2F2622)
    }
    val paperMuted = when {
        readerDark -> colors.muted
        else -> Color(0xFF7A6859)
    }
    val paperBorder = when {
        readerDark -> colors.line
        else -> Color(0x47786048)
    }
    val timelineCardBg = if (readerDark) {
        colors.cardElevated.copy(alpha = 0.85f)
    } else {
        Color(0xFFFCF7EE)
    }

    val (frontmatter, cleanBody) = remember(article.content) {
        parseFrontmatterAndBody(article.content)
    }
    val blocks = remember(cleanBody) { parseMarkdownBlocks(cleanBody) }
    val useSerif = isDiary || article.sectionId == "books" || article.sectionId == "reading"

    LaunchedEffect(article.rel) {
        val saved = config.getStudyScroll(article.charId, article.sectionId, article.rel)
        if (saved > 0) scrollState.scrollTo(saved)
    }

    LaunchedEffect(scrollState.value) {
        config.saveStudyScroll(article.charId, article.sectionId, article.rel, scrollState.value)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(outerBg)
    ) {
        // Top reader chrome
        Surface(color = colors.card.copy(alpha = 0.96f), modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回书房", tint = colors.ink)
                }
                Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                    Text(article.title, color = colors.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        text = if (loading) "${article.sectionName} · 同步中…" else "${article.sectionName} · 已缓存可离线阅读",
                        color = colors.muted,
                        fontSize = 11.sp
                    )
                }
                IconButton(onClick = {
                    fontSizeSp = (fontSizeSp - 1).coerceAtLeast(13)
                    config.studyFontSizeSp = fontSizeSp
                }, modifier = Modifier.size(32.dp)) {
                    Text("A-", color = colors.ink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                IconButton(onClick = {
                    fontSizeSp = (fontSizeSp + 1).coerceAtMost(24)
                    config.studyFontSizeSp = fontSizeSp
                }, modifier = Modifier.size(32.dp)) {
                    Text("A+", color = colors.ink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                IconButton(onClick = {
                    readerDark = !readerDark
                }, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = if (readerDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                        contentDescription = "切换护眼纸色/暗夜",
                        tint = colors.accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(horizontal = 14.dp, vertical = 14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = paperCardBg,
                border = BorderStroke(1.dp, paperBorder),
                shadowElevation = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 22.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Clean parsed diary/article header (replaces raw English YAML frontmatter!)
                    if (frontmatter != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = frontmatter.date.ifBlank { article.title },
                                        color = paperInk,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (frontmatter.weekday.isNotBlank()) {
                                        Text(frontmatter.weekday, color = paperMuted, fontSize = 13.sp)
                                    }
                                }
                                if (frontmatter.mood.isNotBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = colors.accent.copy(alpha = 0.14f),
                                        border = BorderStroke(1.dp, colors.accent.copy(alpha = 0.35f))
                                    ) {
                                        Text(
                                            text = frontmatter.mood,
                                            color = if (readerDark) colors.ink else (if (isCaleb) Color(0xFF9C5218) else Color(0xFF8C2D34)),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                            if (frontmatter.tags.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    frontmatter.tags.forEach { tag ->
                                        Surface(
                                            shape = RoundedCornerShape(999.dp),
                                            color = paperMuted.copy(alpha = 0.12f)
                                        ) {
                                            Text(
                                                text = "#$tag",
                                                color = paperMuted,
                                                fontSize = 11.sp,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            HorizontalDivider(color = paperMuted.copy(alpha = 0.28f))
                        }
                    } else {
                        Text(
                            text = article.title,
                            color = paperInk,
                            fontSize = (fontSizeSp + 4).sp,
                            fontFamily = if (useSerif) FontFamily.Serif else FontFamily.Default,
                            fontWeight = FontWeight.Bold,
                            lineHeight = (fontSizeSp + 11).sp
                        )
                        HorizontalDivider(color = paperMuted.copy(alpha = 0.28f))
                    }

                    // Render parsed Markdown blocks (headings, timelines, quotes, lists, paragraphs)
                    blocks.forEach { block ->
                        when (block) {
                            is MdBlock.Heading -> {
                                val hSize = when (block.level) {
                                    1 -> fontSizeSp + 3
                                    2 -> fontSizeSp + 1
                                    else -> fontSizeSp
                                }
                                Text(
                                    text = formatInlineMarkdown(block.text, if (block.level == 1) colors.accent else paperInk, colors.accent),
                                    fontSize = hSize.sp,
                                    fontFamily = if (useSerif) FontFamily.Serif else FontFamily.Default,
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = (hSize + 8).sp,
                                    modifier = Modifier.padding(top = if (block.level == 1) 8.dp else 4.dp)
                                )
                            }
                            is MdBlock.Divider -> {
                                HorizontalDivider(color = paperMuted.copy(alpha = 0.25f), modifier = Modifier.padding(vertical = 4.dp))
                            }
                            is MdBlock.Quote -> {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = paperMuted.copy(alpha = 0.10f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(modifier = Modifier.fillMaxWidth()) {
                                        Box(
                                            modifier = Modifier
                                                .width(3.dp)
                                                .heightIn(min = 28.dp)
                                                .background(colors.accent.copy(alpha = 0.65f))
                                        )
                                        Text(
                                            text = formatInlineMarkdown(block.text, paperMuted, colors.accent),
                                            fontSize = (fontSizeSp - 1).sp,
                                            fontStyle = FontStyle.Italic,
                                            lineHeight = (fontSizeSp * 1.7f).sp,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                                        )
                                    }
                                }
                            }
                            is MdBlock.BulletList -> {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    block.items.forEach { li ->
                                        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text("•", color = colors.accent, fontSize = fontSizeSp.sp, fontWeight = FontWeight.Bold)
                                            Text(
                                                text = formatInlineMarkdown(li, paperInk.copy(alpha = 0.94f), colors.accent),
                                                fontSize = fontSizeSp.sp,
                                                lineHeight = (fontSizeSp * 1.72f).sp,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                }
                            }
                            is MdBlock.Timeline -> {
                                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                    block.entries.forEach { entry ->
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = timelineCardBg,
                                            border = BorderStroke(1.dp, paperBorder),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 11.dp),
                                                verticalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    if (entry.time.isNotBlank()) {
                                                        Surface(
                                                            shape = RoundedCornerShape(6.dp),
                                                            color = colors.accent.copy(alpha = 0.18f)
                                                        ) {
                                                            Text(
                                                                text = entry.time,
                                                                color = if (readerDark) colors.ink else colors.accent,
                                                                fontSize = 11.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                            )
                                                        }
                                                    }
                                                    Text(
                                                        text = formatInlineMarkdown(entry.title, paperInk, colors.accent),
                                                        fontSize = 14.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                }
                                                if (entry.location.isNotBlank()) {
                                                    Text(
                                                        text = "📍 ${entry.location}",
                                                        color = paperMuted,
                                                        fontSize = 12.sp
                                                    )
                                                }
                                                if (entry.desc.isNotBlank()) {
                                                    Text(
                                                        text = formatInlineMarkdown(entry.desc, paperInk.copy(alpha = 0.88f), colors.accent),
                                                        fontSize = 13.sp,
                                                        lineHeight = 20.sp
                                                    )
                                                }
                                                if (entry.monologue.isNotBlank()) {
                                                    Surface(
                                                        shape = RoundedCornerShape(8.dp),
                                                        color = colors.accent.copy(alpha = 0.08f),
                                                        modifier = Modifier.fillMaxWidth()
                                                    ) {
                                                        Text(
                                                            text = entry.monologue,
                                                            color = paperMuted,
                                                            fontSize = 12.sp,
                                                            fontStyle = FontStyle.Italic,
                                                            lineHeight = 19.sp,
                                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            is MdBlock.Paragraph -> {
                                val indented = if (isDiary) "　　${block.text}" else block.text
                                Text(
                                    text = formatInlineMarkdown(indented, paperInk.copy(alpha = 0.94f), colors.accent),
                                    fontSize = fontSizeSp.sp,
                                    fontFamily = if (useSerif) FontFamily.Serif else FontFamily.Default,
                                    lineHeight = (fontSizeSp * 1.85f).sp
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Image(
                            painter = painterResource(R.drawable.chibi_vinyl),
                            contentDescription = null,
                            modifier = Modifier.size(68.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(22.dp))
        }
    }
}

@Composable
private fun AlbumGridTile(
    photo: AlbumPhoto,
    homelandApi: HomelandApiClient,
    imageCache: HomelandImageCache,
    onClick: () -> Unit
) {
    val fullUrl = remember(photo.url) { homelandApi.fullUrl(photo.url) }
    var bmp by remember(fullUrl) { mutableStateOf(imageCache.getMemoryCached(fullUrl, 420)) }

    LaunchedEffect(fullUrl) {
        if (bmp == null) {
            bmp = imageCache.loadBitmap(fullUrl, 420)
        }
    }

    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x22FFFFFF))
            .clickable(onClick = onClick)
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp!!.asImageBitmap(),
                contentDescription = photo.file,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.Photo,
                contentDescription = null,
                tint = TextMuted.copy(alpha = 0.45f),
                modifier = Modifier.align(Alignment.Center).size(26.dp)
            )
        }
        if (photo.tag.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color(0xB3140D0E),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(5.dp)
            ) {
                Text(
                    text = photo.tag,
                    color = Color.White,
                    fontSize = 9.sp,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun AlbumLightboxDialog(
    photo: AlbumPhoto,
    homelandApi: HomelandApiClient,
    imageCache: HomelandImageCache,
    onDismiss: () -> Unit
) {
    val fullUrl = remember(photo.url) { homelandApi.fullUrl(photo.url) }
    var bmp by remember(fullUrl) { mutableStateOf(imageCache.getMemoryCached(fullUrl, 1600)) }

    LaunchedEffect(fullUrl) {
        if (bmp == null) {
            bmp = imageCache.loadBitmap(fullUrl, 1600)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xEE120D0E))
                .clickable { onDismiss() }
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp!!.asImageBitmap(),
                    contentDescription = photo.file,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                )
            } else {
                CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center))
            }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(20.dp)
            ) {
                Text(photo.date, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                if (photo.tag.isNotBlank()) {
                    Text(photo.tag, color = Color.White.copy(alpha = 0.72f), fontSize = 11.sp)
                }
            }
            Surface(
                onClick = onDismiss,
                shape = CircleShape,
                color = Color(0x882B2224),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(18.dp)
                    .size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
private fun StudyEmptyState(isCaleb: Boolean, text: String, colors: StudyThemeColors) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Image(
            painter = painterResource(R.drawable.chibi_vinyl),
            contentDescription = null,
            modifier = Modifier.size(96.dp)
        )
        Text(text, color = colors.muted, fontSize = 13.sp)
    }
}
