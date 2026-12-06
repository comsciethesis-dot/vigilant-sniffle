package com.vedit.studio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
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
import com.vedit.feature.media.MediaPreviewScreen
import com.vedit.feature.projects.ProjectsScreen
import com.vedit.feature.projects.WorkspaceScreen
import com.vedit.feature.settings.DeviceCapabilitiesScreen
import com.vedit.feature.settings.SettingsScreen

/** Top-level sections. Only sections that work are listed (UI-02): Projects and Settings in Milestone 1. */
private enum class Section(val route: String, val label: String, val icon: ImageVector) {
    PROJECTS("projects", "Projects", Icons.Outlined.Movie),
    SETTINGS("settings", "Settings", Icons.Outlined.Settings),
}

private object Routes {
    const val WORKSPACE = "project/{projectId}"
    const val PREVIEW = "project/{projectId}/media/{mediaId}"
    const val DEVICE = "settings/device"
    fun workspace(id: String) = "project/$id"
    fun preview(projectId: String, mediaId: String) = "project/$projectId/media/$mediaId"
}

@Composable
fun VeditNavHost() {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val showBar = Section.entries.any { it.route == route }
    Scaffold(
        bottomBar = {
            if (showBar) {
                NavigationBar {
                    Section.entries.forEach { s ->
                        NavigationBarItem(
                            selected = route == s.route,
                            onClick = {
                                nav.navigate(s.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(s.icon, contentDescription = null) },
                            label = { Text(s.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            NavHost(nav, startDestination = Section.PROJECTS.route) {
                composable(Section.PROJECTS.route) {
                    ProjectsScreen(onOpenProject = { id -> nav.navigate(Routes.workspace(id)) { launchSingleTop = true } })
                }
                composable(Section.SETTINGS.route) {
                    SettingsScreen(onOpenDeviceCapabilities = { nav.navigate(Routes.DEVICE) })
                }
                composable(Routes.DEVICE) { DeviceCapabilitiesScreen(onBack = { nav.popBackStack() }) }
                composable(Routes.WORKSPACE, arguments = listOf(navArgument("projectId") { type = NavType.StringType })) { backStack ->
                    val projectId = backStack.arguments?.getString("projectId").orEmpty()
                    WorkspaceScreen(
                        onBack = { nav.popBackStack() },
                        onPreview = { mediaId -> nav.navigate(Routes.preview(projectId, mediaId)) },
                        onOpenSettings = {
                            nav.navigate(Section.SETTINGS.route) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                            }
                        },
                    )
                }
                composable(
                    Routes.PREVIEW,
                    arguments = listOf(navArgument("projectId") { type = NavType.StringType }, navArgument("mediaId") { type = NavType.StringType }),
                ) { MediaPreviewScreen(onBack = { nav.popBackStack() }) }
            }
        }
    }
}
