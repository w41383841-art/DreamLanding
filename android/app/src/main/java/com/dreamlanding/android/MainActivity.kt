package com.dreamlanding.android

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.dreamlanding.android.services.NotePollService
import com.dreamlanding.android.ui.screens.*
import com.dreamlanding.android.ui.theme.*

private enum class NavTab(val label: String, val icon: ImageVector) {
    HOME("首页", Icons.Rounded.Home),
    PARCELS("取件", Icons.Rounded.Inventory2),
    TODOS("待办", Icons.Rounded.CheckCircle),
    SMARTHOME("家居", Icons.Rounded.Lightbulb),
    LIFE("生活", Icons.Rounded.Favorite),
    SETTINGS("设置", Icons.Rounded.Settings)
}

class MainActivity : ComponentActivity() {

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as DreamLandingApp
        NotePollService.startIfEnabled(this, app.config)

        setContent {
            DreamLandingTheme {
                var currentTab by remember { mutableStateOf(NavTab.HOME) }
                Scaffold(
                    containerColor = BgObsidian,
                    bottomBar = {
                        NavigationBar(containerColor = CardSurface) {
                            NavTab.entries.forEach { tab ->
                                NavigationBarItem(
                                    selected = currentTab == tab,
                                    onClick = { currentTab = tab },
                                    icon = { Icon(tab.icon, contentDescription = tab.label) },
                                    label = { Text(tab.label) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = AccentCrimson,
                                        selectedTextColor = AccentCrimson,
                                        unselectedIconColor = TextMuted,
                                        unselectedTextColor = TextMuted,
                                        indicatorColor = PastelRose
                                    )
                                )
                            }
                        }
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        when (currentTab) {
                            NavTab.HOME -> HomeScreen(
                                config = app.config,
                                api = app.api,
                                onGoSettings = { currentTab = NavTab.SETTINGS },
                                onGoParcels = { currentTab = NavTab.PARCELS },
                                onGoTodos = { currentTab = NavTab.TODOS },
                                onGoLife = { currentTab = NavTab.LIFE },
                                onGoSmartHome = { currentTab = NavTab.SMARTHOME }
                            )
                            NavTab.PARCELS -> ParcelsScreen(config = app.config, api = app.api)
                            NavTab.TODOS -> TodosScreen(config = app.config, api = app.api)
                            NavTab.SMARTHOME -> SmartHomeScreen(config = app.config, api = app.api)
                            NavTab.LIFE -> LifeScreen(config = app.config, api = app.api)
                            NavTab.SETTINGS -> SettingsScreen(
                                config = app.config,
                                api = app.api,
                                onRequestPermissions = { requestCorePermissions() }
                            )
                        }
                    }
                }
            }
        }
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
