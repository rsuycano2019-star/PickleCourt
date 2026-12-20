package com.picklecourt.app.ui.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsTennis
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.picklecourt.app.ui.about.FeaturesScreen
import com.picklecourt.app.ui.courts.CourtsScreen
import com.picklecourt.app.ui.history.HistoryScreen
import com.picklecourt.app.ui.queue.QueueScreen
import com.picklecourt.app.ui.scoring.LiveScoringScreen
import com.picklecourt.app.ui.settings.SettingsScreen
import com.picklecourt.app.ui.theme.Charcoal
import com.picklecourt.app.ui.theme.Slate
import com.picklecourt.app.ui.theme.TextSecondary
import com.picklecourt.app.ui.theme.Volt

enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    COURTS("courts", "Courts", Icons.Filled.SportsTennis),
    QUEUE("queue", "Queue", Icons.Filled.Groups),
    HISTORY("history", "History", Icons.Filled.History),
    SETTINGS("settings", "Settings", Icons.Filled.Settings)
}

private const val SCORE_ROUTE = "score/{courtId}"

@Composable
fun AppNav() {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val showBar = Tab.entries.any { it.route == route }

    Scaffold(
        containerColor = Charcoal,
        bottomBar = {
            if (showBar) {
                NavigationBar(containerColor = Slate) {
                    Tab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = route == tab.route,
                            onClick = {
                                nav.navigate(tab.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Charcoal,
                                selectedTextColor = Volt,
                                indicatorColor = Volt,
                                unselectedIconColor = TextSecondary,
                                unselectedTextColor = TextSecondary
                            )
                        )
                    }
                }
            }
        }
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = Tab.COURTS.route,
            modifier = Modifier.padding(padding)
        ) {
            composable(Tab.COURTS.route) {
                CourtsScreen(onOpenCourt = { id -> nav.navigate("score/$id") })
            }
            composable(Tab.QUEUE.route) { QueueScreen() }
            composable(Tab.HISTORY.route) { HistoryScreen() }
            composable(Tab.SETTINGS.route) { SettingsScreen(onOpenFeatures = { nav.navigate("features") }) }
            composable("features") { FeaturesScreen(onBack = { nav.popBackStack() }) }
            composable(
                route = SCORE_ROUTE,
                arguments = listOf(navArgument("courtId") { type = NavType.LongType })
            ) { entry ->
                val courtId = entry.arguments?.getLong("courtId") ?: 0L
                LiveScoringScreen(courtId = courtId, onBack = { nav.popBackStack() })
            }
        }
    }
}
