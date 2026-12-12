package com.vedit.studio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import android.net.Uri
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.vedit.feature.ai.AiStudioScreen
import com.vedit.feature.editor.EditorScreen
import com.vedit.feature.effects.EffectsStudioScreen
import com.vedit.feature.media.MediaPreviewScreen
import com.vedit.feature.projects.ProjectsScreen
import com.vedit.feature.projects.WorkspaceScreen
import com.vedit.feature.settings.DeviceCapabilitiesScreen
import com.vedit.feature.settings.OpenSourceLicencesScreen
import com.vedit.feature.settings.SettingsScreen

/**
 * Top-level sections. Only sections that work are listed (UI-02): Projects, Editor (Milestone 2, UI-06),
 * Effects Studio (Milestone 5, UI-07), AI Studio (Milestone 7, UI-08) and Settings. The editor is full-screen and landscape, so the bar is not shown on it.
 */
private enum class Section(val route: String, val label: String, val icon: ImageVector) {
    PROJECTS("projects", "Projects", Icons.Outlined.Movie),
    EDITOR("editor", "Editor", Icons.Outlined.ContentCut),
    /** Effects Studio (Milestone 5, UI-07). */
    EFFECTS("effects", "Effects", Icons.Outlined.AutoAwesome),
    /** AI Studio (Milestone 7, UI-08). */
    AI("ai", "AI", Icons.Outlined.Memory),
    SETTINGS("settings", "Settings", Icons.Outlined.Settings),
}

private object Routes {
    const val EDITOR = "editor?projectId={projectId}"
    const val WORKSPACE = "project/{projectId}"
    const val PREVIEW = "project/{projectId}/media/{mediaId}"
    const val DEVICE = "settings/device"
    const val LICENCES = "settings/licences"
    /** Without an id the editor resumes the last project (UI-06). */
    fun editor(id: String?) = if (id == null) "editor" else "editor?projectId=$id"
    fun workspace(id: String) = "project/$id"
    fun preview(projectId: String, mediaId: String) = "project/$projectId/media/$mediaId"
}

@Composable
fun VeditNavHost(incomingVedit: Uri?, onIncomingHandled: () -> Unit) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val showBar = route == Section.PROJECTS.route || route == Section.SETTINGS.route || route == Section.EFFECTS.route || route == Section.AI.route
    // PRJ-21: a .vedit file opened from another app is offered for import on the Projects screen.
    LaunchedEffect(incomingVedit) {
        if (incomingVedit != null && nav.currentDestination?.route != Section.PROJECTS.route) {
            nav.navigate(Section.PROJECTS.route) {
                popUpTo(nav.graph.findStartDestination().id)
                launchSingleTop = true
            }
        }
    }
    Scaffold(
        bottomBar = {
            if (showBar) {
                NavigationBar {
                    Section.entries.forEach { s ->
                        NavigationBarItem(
                            selected = route == s.route,
                            onClick = {
                                if (s == Section.EDITOR) {
                                    // Back from the editor always returns to Projects.
                                    nav.navigate(Routes.editor(null)) {
                                        popUpTo(nav.graph.findStartDestination().id)
                                        launchSingleTop = true
                                    }
                                } else {
                                    nav.navigate(s.route) {
                                        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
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
                    ProjectsScreen(
                        onOpenProject = { id -> nav.navigate(Routes.editor(id)) { launchSingleTop = true } },
                        incomingVedit = incomingVedit,
                        onIncomingHandled = onIncomingHandled,
                    )
                }
                composable(
                    Routes.EDITOR,
                    arguments = listOf(navArgument("projectId") { type = NavType.StringType; nullable = true; defaultValue = null }),
                ) {
                    EditorScreen(
                        onBack = { nav.popBackStack() },
                        onOpenProjectWorkspace = { id -> nav.navigate(Routes.workspace(id)) { launchSingleTop = true } },
                        onGoToProjects = { nav.popBackStack(Section.PROJECTS.route, inclusive = false) },
                    )
                }
                composable(Section.EFFECTS.route) {
                    // "Add to project" opens the editor on the last project, which adds the effect at its playhead.
                    EffectsStudioScreen(onOpenEditor = {
                        nav.navigate(Routes.editor(null)) {
                            popUpTo(nav.graph.findStartDestination().id)
                            launchSingleTop = true
                        }
                    })
                }
                composable(Section.AI.route) { AiStudioScreen() }
                composable(Section.SETTINGS.route) {
                    SettingsScreen(onOpenDeviceCapabilities = { nav.navigate(Routes.DEVICE) }, onOpenLicences = { nav.navigate(Routes.LICENCES) })
                }
                composable(Routes.DEVICE) { DeviceCapabilitiesScreen(onBack = { nav.popBackStack() }) }
                composable(Routes.LICENCES) { OpenSourceLicencesScreen(onBack = { nav.popBackStack() }) }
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
