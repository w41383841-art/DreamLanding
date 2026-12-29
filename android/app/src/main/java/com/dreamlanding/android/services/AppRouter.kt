package com.dreamlanding.android.services

import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

enum class AppDestination(
    val routeKey: String,
    val label: String,
    val subtitle: String,
    val isHomeland: Boolean = false
) {
    HOME("home", "首页", "仪表盘与今日值班", false),
    PARCELS("parcels", "取件", "快递取件码看板", false),
    TODOS("todos", "待办", "今日清单与同步", false),
    SMARTHOME("smarthome", "家居", "米家房间与快捷控制", false),
    LIFE("life", "生活", "睡眠、健康、排班与经期", false),
    SETTINGS("settings", "设置", "连接、定位与权限", false),
    MEET("meet", "见面", "7843 实景见面室", true),
    STUDY("study", "书房", "日记 · 共读 · 夜航 · 相册", true),
    THEATER("theater", "小剧场", "独立剧目与流式续写", true)
}

data class AppRouteRequest(
    val id: String = UUID.randomUUID().toString(),
    val destination: AppDestination,
    val charId: String? = null,
    val section: String? = null,
    val itemId: String? = null
)

/**
 * Global in-app deep-link bus.
 * Handles notification clicks, home-screen widget taps, and `guichu://` / `dreamlanding://` URLs
 * reliably across both cold start and warm resume.
 */
object AppRouter {
    const val EXTRA_DEEP_LINK = "extra_deep_link"

    private val _pendingRoute = MutableStateFlow<AppRouteRequest?>(null)
    val pendingRoute: StateFlow<AppRouteRequest?> = _pendingRoute.asStateFlow()

    fun handleIntent(intent: Intent?): Boolean {
        if (intent == null) return false
        val extraLink = intent.getStringExtra(EXTRA_DEEP_LINK)
        if (!extraLink.isNullOrBlank() && handleDeepLink(extraLink)) {
            return true
        }
        val data = intent.data
        if (data != null && handleUri(data)) {
            return true
        }
        return false
    }

    fun handleDeepLink(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.contains("://")) {
            return handleUri(Uri.parse(trimmed))
        }
        val dest = AppDestination.entries.firstOrNull { it.routeKey.equals(trimmed, ignoreCase = true) }
            ?: return false
        _pendingRoute.value = AppRouteRequest(destination = dest)
        return true
    }

    fun handleUri(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase().orEmpty()
        if (scheme != "guichu" && scheme != "dreamlanding") return false
        val host = uri.host?.lowercase().orEmpty()
        val firstPath = uri.pathSegments.firstOrNull()?.lowercase().orEmpty()
        val target = host.ifBlank { firstPath }
        val dest = when (target) {
            "home" -> AppDestination.HOME
            "parcels" -> AppDestination.PARCELS
            "todos" -> AppDestination.TODOS
            "smarthome" -> AppDestination.SMARTHOME
            "life" -> AppDestination.LIFE
            "settings" -> AppDestination.SETTINGS
            "meet" -> AppDestination.MEET
            "study", "stories", "diary", "library" -> AppDestination.STUDY
            "theater", "roleplay" -> AppDestination.THEATER
            else -> return false
        }
        val charId = uri.getQueryParameter("char_id") ?: uri.getQueryParameter("char")
        val section = uri.getQueryParameter("section")
        val itemId = uri.getQueryParameter("item") ?: uri.getQueryParameter("id")
        _pendingRoute.value = AppRouteRequest(
            destination = dest,
            charId = charId?.takeIf { it.isNotBlank() },
            section = section?.takeIf { it.isNotBlank() },
            itemId = itemId?.takeIf { it.isNotBlank() }
        )
        return true
    }

    fun navigate(destination: AppDestination, charId: String? = null, section: String? = null) {
        _pendingRoute.value = AppRouteRequest(
            destination = destination,
            charId = charId,
            section = section
        )
    }

    fun consume(requestId: String) {
        if (_pendingRoute.value?.id == requestId) {
            _pendingRoute.value = null
        }
    }
}
