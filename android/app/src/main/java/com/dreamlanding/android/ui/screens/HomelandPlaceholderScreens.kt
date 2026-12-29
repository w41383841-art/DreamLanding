package com.dreamlanding.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dreamlanding.android.data.ConfigStore
import com.dreamlanding.android.ui.theme.*

@Composable
fun HomelandMeetPreviewScreen(
    config: ConfigStore,
    onGoSettings: () -> Unit,
    onBackHome: () -> Unit
) {
    HomelandStageScaffold(
        title = "见面",
        subtitle = "7843 实景见面室 · 秦彻",
        icon = Icons.Rounded.Favorite,
        accent = AccentCrimson,
        cardBase = PastelRose,
        cardStripe = PastelRoseStripe,
        endpointLabel = "后端地址：${config.homelandUrl}",
        highlights = listOf(
            "保留 7843 暗调氛围 + 暖纸日间双主题切换",
            "实景场景底图本地磁盘缓存（ETag 协商秒开）",
            "旁白斜体与台词底块区分、断网发送不吞字一键重试",
            "前台 2.5s 实时同步，退后台无缝交回低频服务提醒"
        ),
        stageNote = "Phase 0+1 导航骨架与路由深链已就位，下一步 Phase 2 接入 7843 实景见面室全量交互。",
        onGoSettings = onGoSettings,
        onBackHome = onBackHome
    )
}

@Composable
fun HomelandStudyPreviewScreen(
    config: ConfigStore,
    onGoSettings: () -> Unit,
    onBackHome: () -> Unit
) {
    HomelandStageScaffold(
        title = "书房",
        subtitle = "日记 · 共读·书架 · 夜航 · 随笔 · 相册",
        icon = Icons.Rounded.MenuBook,
        accent = AccentAmber,
        cardBase = PastelWarmGold,
        cardStripe = PastelWarmGoldStripe,
        endpointLabel = "后端地址：${config.homelandUrl}/api/library",
        highlights = listOf(
            "顶部横向标签：日记 / 共读·书架 / 夜航 / 随笔 / 相册",
            "微信读书风阅读器：暖亚麻纸 + 夜间护眼模式，宽行距边距",
            "自动记忆阅读进度（点书直接续读）+ 最近 3 篇离线缓存",
            "全文搜索 + 新日记/新章节静默后台通知直达"
        ),
        stageNote = "Phase 0+1 导航骨架与路由深链已就位，下一步 Phase 2 直连 7843 Obsidian 书库与相册。",
        onGoSettings = onGoSettings,
        onBackHome = onBackHome
    )
}

@Composable
fun HomelandTheaterPreviewScreen(
    config: ConfigStore,
    onGoSettings: () -> Unit,
    onBackHome: () -> Unit
) {
    HomelandStageScaffold(
        title = "小剧场",
        subtitle = "独立剧目会话 · 与正史记忆严格隔离",
        icon = Icons.Rounded.AutoStories,
        accent = CalebBlueDark,
        cardBase = PastelLavender,
        cardStripe = PastelLavenderStripe,
        endpointLabel = "隔离服务：qinganew-roleplay (8876)",
        highlights = listOf(
            "独立多剧目会话管理（开新剧场 / 切旧剧目 / 清理剧目）",
            "SSE 流式正文输出，与日常和见面记忆完全隔离不串戏",
            "暗绯 × 雾金剧场帷幕视觉，一眼区分小剧场与正史见面"
        ),
        stageNote = "Phase 3 将为 Linux 8876 补上 Tailscale 内网鉴权代理后直接接通。",
        onGoSettings = onGoSettings,
        onBackHome = onBackHome
    )
}

@Composable
private fun HomelandStageScaffold(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    cardBase: Color,
    cardStripe: Color,
    endpointLabel: String,
    highlights: List<String>,
    stageNote: String,
    onGoSettings: () -> Unit,
    onBackHome: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgObsidian)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBackHome) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "返回首页", tint = TextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text(subtitle, color = TextMuted, fontSize = 12.sp)
            }
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(26.dp))
        }

        PastelStripedCard(
            baseColor = cardBase,
            stripeColor = cardStripe,
            cornerRadius = 22.dp
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(endpointLabel, color = accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                highlights.forEach { line ->
                    Row(verticalAlignment = Alignment.Top) {
                        Text("· ", color = accent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text(line, color = TextPrimary, fontSize = 13.sp, lineHeight = 20.sp)
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = CardSurface,
            shadowElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(stageNote, color = TextMuted, fontSize = 12.sp, lineHeight = 18.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onGoSettings) {
                        Text("去设置核对家园地址", fontSize = 12.sp)
                    }
                    TextButton(onClick = onBackHome) {
                        Text("回首页", color = TextMuted, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}
