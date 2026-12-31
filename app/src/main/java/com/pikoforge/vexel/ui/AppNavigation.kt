package com.pikoforge.vexel.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.pikoforge.vexel.R
import com.pikoforge.vexel.VexelApplication
import com.pikoforge.vexel.ui.screen.DashboardScreen
import com.pikoforge.vexel.ui.screen.GamesScreen
import com.pikoforge.vexel.ui.screen.SettingsScreen
import com.pikoforge.vexel.ui.screen.SystemInfoScreen
import com.pikoforge.vexel.ui.screen.TweaksScreen

sealed class VexelDestination(
    val route: String,
    @StringRes val labelRes: Int,
    val icon: ImageVector
) {
    object Dashboard : VexelDestination("dashboard", R.string.nav_dashboard, Icons.Filled.Dashboard)
    object Games : VexelDestination("games", R.string.nav_game, Icons.Filled.Gamepad)
    object Tweaks : VexelDestination("tweaks", R.string.nav_tweaks, Icons.Filled.Tune)
    object SystemInfo : VexelDestination("system_info", R.string.nav_system_info, Icons.Filled.Info)
    object Settings : VexelDestination("settings", R.string.nav_settings, Icons.Filled.Settings)

    companion object {
        val tabs: List<VexelDestination> = listOf(Dashboard, Games, Tweaks, SystemInfo, Settings)
    }
}

@Composable
fun AppNavigation() {
    val app = VexelApplication.instance
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    Scaffold(
        bottomBar = {
            NavigationBar {
                VexelDestination.tabs.forEach { dest ->
                    val label = stringResource(dest.labelRes)
                    NavigationBarItem(
                        selected = currentRoute == dest.route,
                        onClick = {
                            navController.navigate(dest.route) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(imageVector = dest.icon, contentDescription = label) },
                        label = { Text(text = label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = VexelDestination.Dashboard.route,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            composable(VexelDestination.Dashboard.route) {
                DashboardScreen(
                    shizukuBridge = app.shizukuBridge,
                    privilegeManager = app.privilegeManager,
                    tweakEngine = app.tweakEngine,
                    gameSessionStore = app.gameSessionStore,
                    telemetryCoordinator = app.telemetryCoordinator,
                    onRequestShizukuPermission = {
                        app.shizukuBridge.requestPermission()
                    }
                )
            }
            composable(VexelDestination.Games.route) {
                GamesScreen(
                    repository = app.installedAppsRepository,
                    profileStore = app.appProfileStore,
                    privilegeManager = app.privilegeManager,
                    onPermissionRequired = {
                        app.shizukuBridge.requestPermission()
                    }
                )
            }
            composable(VexelDestination.Tweaks.route) {
                TweaksScreen(
                    nativeEngine = app.nativeEngine,
                    tweakEngine = app.tweakEngine,
                    privilegeManager = app.privilegeManager
                )
            }
            composable(VexelDestination.SystemInfo.route) {
                SystemInfoScreen(nativeEngine = app.nativeEngine)
            }
            composable(VexelDestination.Settings.route) {
                SettingsScreen()
            }
        }
    }
}
