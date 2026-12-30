package com.dreamlanding.android

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.WindowCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dreamlanding.android.services.AppDestination
import com.dreamlanding.android.services.AppRouter
import com.dreamlanding.android.services.NoteNotifier
import com.dreamlanding.android.services.NotePollService
import com.dreamlanding.android.ui.screens.*
import com.dreamlanding.android.ui.theme.*

private fun iconForDestination(dest: AppDestination): ImageVector = when (dest) {
    AppDestination.HOME -> Icons.Rounded.Home
    AppDestination.PARCELS -> Icons.Rounded.Inventory2
    AppDestination.TODOS -> Icons.Rounded.CheckCircle
    AppDestination.SMARTHOME -> Icons.Rounded.Lightbulb
    AppDestination.LIFE -> Icons.Rounded.Favorite
    AppDestination.SETTINGS -> Icons.Rounded.Settings
    AppDestination.MEET -> Icons.Rounded.NightlightRound
    AppDestination.STUDY -> Icons.Rounded.MenuBook
    AppDestination.THEATER -> Icons.Rounded.AutoStories
}

private fun tintForDestination(dest: AppDestination): Color = when (dest) {
    AppDestination.HOME -> AccentCrimson
    AppDestination.PARCELS -> AccentAmber
    AppDestination.TODOS -> AccentCrimson
    AppDestination.SMARTHOME -> AccentAmber
    AppDestination.LIFE -> AccentCrimson
    AppDestination.SETTINGS -> TextMuted
    AppDestination.MEET -> AccentCrimson
    AppDestination.STUDY -> AccentAmber
    AppDestination.THEATER -> CalebBlueDark
}

class MainActivity : ComponentActivity() {

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val app = application as DreamLandingApp
        NotePollService.startIfEnabled(this, app.config)
        AppRouter.handleIntent(intent)

        setContent {
            DreamLandingTheme {
                var currentDest by remember { mutableStateOf(AppDestination.HOME) }
                var isDrawerOpen by remember { mutableStateOf(false) }
                val pendingRoute by AppRouter.pendingRoute.collectAsState()

                LaunchedEffect(pendingRoute) {
                    val req = pendingRoute ?: return@LaunchedEffect
                    isDrawerOpen = false
                    currentDest = req.destination
                    if (req.destination == AppDestination.HOME) {
                        NoteNotifier.clearAllNoteNotifications(this@MainActivity)
                    }
                    AppRouter.consume(req.id)
                }

                BackHandler(enabled = isDrawerOpen || currentDest != AppDestination.HOME) {
                    if (isDrawerOpen) {
                        isDrawerOpen = false
                    } else {
                        currentDest = AppDestination.HOME
                    }
                }

                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .imePadding(),
                    color = BgObsidian
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        // Full-screen active page (no bottom tab bar crowding)
                        when (currentDest) {
                            AppDestination.HOME -> HomeScreen(
                                config = app.config,
                                api = app.api,
                                onGoSettings = { currentDest = AppDestination.SETTINGS },
                                onGoParcels = { currentDest = AppDestination.PARCELS },
                                onGoTodos = { currentDest = AppDestination.TODOS },
                                onGoLife = { currentDest = AppDestination.LIFE },
                                onGoSmartHome = { currentDest = AppDestination.SMARTHOME }
                            )
                            AppDestination.PARCELS -> ParcelsScreen(config = app.config, api = app.api)
                            AppDestination.TODOS -> TodosScreen(config = app.config, api = app.api)
                            AppDestination.SMARTHOME -> SmartHomeScreen(config = app.config, api = app.api)
                            AppDestination.LIFE -> LifeScreen(config = app.config, api = app.api)
                            AppDestination.SETTINGS -> SettingsScreen(
                                config = app.config,
                                api = app.api,
                                onRequestPermissions = { requestCorePermissions() },
                                onOpenHomeland = { dest -> currentDest = dest }
                            )
                            AppDestination.MEET -> MeetScreen(
                                config = app.config,
                                homelandApi = app.homelandApi,
                                imageCache = app.imageCache,
                                onBackHome = { currentDest = AppDestination.HOME }
                            )
                            AppDestination.STUDY -> StudyScreen(
                                config = app.config,
                                homelandApi = app.homelandApi,
                                imageCache = app.imageCache,
                                onBackHome = { currentDest = AppDestination.HOME }
                            )
                            AppDestination.THEATER -> TheaterScreen(
                                config = app.config,
                                roleplayApi = app.roleplayApi,
                                onBackHome = { currentDest = AppDestination.HOME }
                            )
                        }

                        // Collapsed bottom-left edge bookmark tab ("☰ 菜单") — tap to open drawer,
                        // never fights Xiaomi HyperOS left-edge swipe-back gesture.
                        AnimatedVisibility(
                            visible = !isDrawerOpen,
                            enter = fadeIn(),
                            exit = fadeOut(),
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(bottom = 52.dp)
                        ) {
                            val bookmarkShape = RoundedCornerShape(
                                topStart = 0.dp,
                                bottomStart = 0.dp,
                                topEnd = 16.dp,
                                bottomEnd = 16.dp
                            )
                            Surface(
                                onClick = { isDrawerOpen = true },
                                shape = bookmarkShape,
                                color = CardSurface.copy(alpha = 0.96f),
                                border = BorderStroke(1.dp, DividerSubtle),
                                modifier = Modifier
                                    .shadow(
                                        elevation = 6.dp,
                                        shape = bookmarkShape,
                                        ambientColor = Color(0x282B2224),
                                        spotColor = Color(0x222B2224)
                                    )
                                    .width(30.dp)
                                    .height(64.dp)
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Menu,
                                        contentDescription = "打开菜单",
                                        tint = AccentCrimson,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        text = "菜单",
                                        color = TextPrimary,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        // Scrim backdrop when drawer is open
                        AnimatedVisibility(
                            visible = isDrawerOpen,
                            enter = fadeIn(),
                            exit = fadeOut()
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color(0x521F1718))
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) { isDrawerOpen = false }
                            )
                        }

                        // Slide-in Side Drawer (Daily group + Homeland group; no Moments, no Chat UI)
                        AnimatedVisibility(
                            visible = isDrawerOpen,
                            enter = slideInHorizontally(initialOffsetX = { -it }),
                            exit = slideOutHorizontally(targetOffsetX = { -it }),
                            modifier = Modifier.align(Alignment.CenterStart)
                        ) {
                            GuichuSideDrawer(
                                currentDest = currentDest,
                                userName = app.config.userName,
                                onSelect = { dest ->
                                    currentDest = dest
                                    isDrawerOpen = false
                                },
                                onClose = { isDrawerOpen = false }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        AppRouter.handleIntent(intent)
    }

    private fun requestCorePermissions() {
        val list = mutableListOf(
            Manifest.permission.RECEIVE_SMS,
            Manifest.permission.READ_SMS,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permLauncher.launch(list.toTypedArray())
    }
}

@Composable
private fun GuichuSideDrawer(
    currentDest: AppDestination,
    userName: String,
    onSelect: (AppDestination) -> Unit,
    onClose: () -> Unit
) {
    val drawerShape = RoundedCornerShape(topEnd = 26.dp, bottomEnd = 26.dp)
    Surface(
        shape = drawerShape,
        color = BgObsidian,
        modifier = Modifier
            .fillMaxHeight()
            .width(276.dp)
            .shadow(
                elevation = 16.dp,
                shape = drawerShape,
                ambientColor = Color(0x382B2224),
                spotColor = Color(0x302B2224)
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Image(
                    painter = painterResource(R.drawable.avatar_sylus),
                    contentDescription = "秦彻",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(14.dp))
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "归处",
                        color = TextPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "秦彻单人版 · 私人空间",
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                }
                Surface(
                    onClick = onClose,
                    shape = CircleShape,
                    color = CardSurface,
                    border = BorderStroke(1.dp, DividerSubtle),
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "收起菜单",
                            tint = TextMuted,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            Text(
                text = "家园",
                color = AccentCrimson,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 6.dp)
            )
            AppDestination.entries.filter { it.isHomeland }.forEach { dest ->
                DrawerNavRow(
                    dest = dest,
                    selected = currentDest == dest,
                    onClick = { onSelect(dest) }
                )
            }

            HorizontalDivider(color = DividerSubtle, modifier = Modifier.padding(vertical = 6.dp))

            Text(
                text = "日常",
                color = TextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 6.dp)
            )
            AppDestination.entries.filter { !it.isHomeland }.forEach { dest ->
                DrawerNavRow(
                    dest = dest,
                    selected = currentDest == dest,
                    onClick = { onSelect(dest) }
                )
            }
        }
    }
}

@Composable
private fun DrawerNavRow(
    dest: AppDestination,
    selected: Boolean,
    onClick: () -> Unit
) {
    val accent = tintForDestination(dest)
    val rowBg = if (selected) {
        if (dest.isHomeland) PastelRose else CardSurface
    } else {
        Color.Transparent
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = rowBg,
        border = if (selected) BorderStroke(1.dp, accent.copy(alpha = 0.24f)) else null,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = if (selected) accent.copy(alpha = 0.14f) else CardSurface,
                modifier = Modifier.size(34.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = iconForDestination(dest),
                        contentDescription = dest.label,
                        tint = if (selected) accent else TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = dest.label,
                    color = if (selected) TextPrimary else TextPrimary.copy(alpha = 0.88f),
                    fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                )
                Text(
                    text = dest.subtitle,
                    color = TextMuted,
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
        }
    }
}
