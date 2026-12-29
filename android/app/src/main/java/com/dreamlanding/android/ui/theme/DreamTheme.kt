package com.dreamlanding.android.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// 秦彻风格：暖亚麻纸 × 暗绯 × 雾金（手账质感，清爽不腻）
val BgObsidian = Color(0xFFF6F2EA)       // 暖亚麻米白底
val CardSurface = Color(0xFFFFFDF9)      // 净纸卡片底
val CardSurfaceAlt = Color(0xFFEDE6DA)   // 浅沙胶囊/徽章底
val AccentCrimson = Color(0xFF9E2F3D)    // 暗绯主色
val AccentCrimsonDark = Color(0xFF2B2224)// 深炭酒黑胶囊按钮
val AccentAmber = Color(0xFFB38653)      // 雾金点缀
val TextPrimary = Color(0xFF2B2224)      // 暖炭墨字
val TextMuted = Color(0xFF7D716A)        // 暖灰褐副字
val DividerSubtle = Color(0xFFE4DBD0)    // 细纸线
val StatusOk = Color(0xFF4A8B6B)         // 雾绿状态色

// 粉彩水彩手账卡片色板（偏低饱和、耐看、和 Q 版酒红沙发绝配）
val PastelMistBlue = Color(0xFFE6ECF1)   // 雾蓝（首页状态卡 / 睡眠）
val PastelMistBlueStripe = Color(0xFFD6E0E9)
val PastelLavender = Color(0xFFECE6F0)   // 烟紫（位置感知 / 经期）
val PastelLavenderStripe = Color(0xFFDFD6E6)
val PastelWarmGold = Color(0xFFF5EBDC)   // 淡雾金（包裹 / 小窝家居）
val PastelWarmGoldStripe = Color(0xFFEBDDC6)
val PastelRose = Color(0xFFF4E4E5)       // 浅绯粉（待办）
val PastelRoseStripe = Color(0xFFEAD4D6)

// 夏以昼风格（暖杏橙 × 晴雾蓝，和暖亚麻纸手账融为一体）
val PastelApricot = Color(0xFFFAECDF)    // 柔杏橙
val PastelApricotStripe = Color(0xFFF1DAC4)
val PastelSkyBlue = Color(0xFFE6EFF7)    // 晴雾蓝
val PastelSkyBlueStripe = Color(0xFFD5E4F0)
val CalebOrange = Color(0xFFD4783F)      // 夏以昼暖橙点缀
val CalebBlueDark = Color(0xFF3A6A90)    // 夏以昼晴蓝按钮
val CalebBlueSoft = Color(0xFF6B96BA)

data class CharacterPalette(
    val id: String,
    val displayName: String,
    val shortName: String,
    val accent: Color,
    val accentDark: Color,
    val secondary: Color,
    val heroBase: Color,
    val heroStripe: Color,
    val heroBorder: Color,
    val noteBase: Color,
    val noteStripe: Color
)

fun paletteForAgent(agentId: String): CharacterPalette = if (agentId == "caleb") {
    CharacterPalette(
        id = "caleb",
        displayName = "夏以昼",
        shortName = "昼",
        accent = CalebOrange,
        accentDark = CalebBlueDark,
        secondary = CalebBlueSoft,
        heroBase = PastelApricot,
        heroStripe = PastelApricotStripe,
        heroBorder = Color(0x28D4783F),
        noteBase = PastelSkyBlue,
        noteStripe = PastelSkyBlueStripe
    )
} else {
    CharacterPalette(
        id = "sylus",
        displayName = "秦彻",
        shortName = "彻",
        accent = AccentCrimson,
        accentDark = AccentCrimsonDark,
        secondary = AccentAmber,
        heroBase = PastelMistBlue,
        heroStripe = PastelMistBlueStripe,
        heroBorder = Color(0x206E8090),
        noteBase = PastelRose,
        noteStripe = PastelRoseStripe
    )
}

private val DreamColorScheme = lightColorScheme(
    primary = AccentCrimson,
    onPrimary = Color.White,
    secondary = AccentAmber,
    onSecondary = Color.White,
    background = BgObsidian,
    onBackground = TextPrimary,
    surface = CardSurface,
    onSurface = TextPrimary,
    surfaceVariant = CardSurfaceAlt,
    onSurfaceVariant = TextMuted,
    outline = DividerSubtle
)

@Composable
fun DreamLandingTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DreamColorScheme,
        content = content
    )
}

/**
 * 柔和彩铅/水彩横纹圆角卡片 —— 复刻梦境登陆手账卡片质感
 */
@Composable
fun PastelStripedCard(
    modifier: Modifier = Modifier,
    baseColor: Color = CardSurface,
    stripeColor: Color = Color(0x0D000000),
    borderColor: Color = Color(0x162B2224),
    cornerRadius: Dp = 22.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    Surface(
        modifier = modifier
            .shadow(
                elevation = 8.dp,
                shape = shape,
                ambientColor = Color(0x284A3828),
                spotColor = Color(0x202B2224)
            )
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = shape,
        color = baseColor,
        border = BorderStroke(0.8.dp, borderColor),
        shadowElevation = 0.dp
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val h = size.height
                val w = size.width
                var y = 6f
                var idx = 0
                while (y < h) {
                    val alpha = if (idx % 3 == 0) 0.55f else 0.30f
                    val stroke = if (idx % 4 == 0) 7f else 4f
                    val xStart = ((idx * 17) % 24).toFloat()
                    val xEnd = w - ((idx * 13) % 28).toFloat()
                    drawLine(
                        color = stripeColor.copy(alpha = alpha),
                        start = Offset(xStart, y),
                        end = Offset(xEnd, y + if (idx % 2 == 0) 1.5f else -1.5f),
                        strokeWidth = stroke
                    )
                    y += 13f
                    idx++
                }
            }
            content()
        }
    }
}
