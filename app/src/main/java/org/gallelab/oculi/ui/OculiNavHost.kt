package org.gallelab.oculi.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlinx.coroutines.launch
import org.gallelab.oculi.OculiApp
import org.gallelab.oculi.R
import org.gallelab.oculi.data.UserSettings
import org.gallelab.oculi.ui.diagnostics.DiagnosticsScreen
import org.gallelab.oculi.ui.download.CorePackScreen
import org.gallelab.oculi.ui.ficha.ChecklistScreen
import org.gallelab.oculi.ui.ficha.FichaScreen
import org.gallelab.oculi.ui.photoid.PhotoIdScreen
import org.gallelab.oculi.ui.preview.ListeningPreviewScreen
import org.gallelab.oculi.ui.preview.MapCollectionPreviewScreen
import org.gallelab.oculi.ui.preview.NightModePreviewScreen
import org.gallelab.oculi.ui.settings.SettingsScreen
import org.gallelab.oculi.ui.theme.OculiTheme
import org.gallelab.oculi.ui.tier.TierSelectionScreen

private enum class StitchTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    IDENTIFY(
        route = "identify",
        labelRes = R.string.nav_photo_id,
        selectedIcon = Icons.Filled.PhotoCamera,
        unselectedIcon = Icons.Outlined.PhotoCamera,
    ),
    MAP(
        route = "map",
        labelRes = R.string.nav_map,
        selectedIcon = Icons.Filled.Map,
        unselectedIcon = Icons.Outlined.Map,
    ),
    COLLECTION(
        route = "collection",
        labelRes = R.string.nav_collection,
        selectedIcon = Icons.Filled.CollectionsBookmark,
        unselectedIcon = Icons.Outlined.CollectionsBookmark,
    ),
    SETTINGS(
        route = "settings",
        labelRes = R.string.nav_settings,
        selectedIcon = Icons.Filled.Tune,
        unselectedIcon = Icons.Outlined.Tune,
    ),
}

private object OculiRoutes {
    const val FICHA = "ficha/{slug}"
    const val PACKS = "packs"
    const val TIER = "tier"
    const val DIAGNOSTICS = "diagnostics"
    const val PREVIEW_LISTENING = "preview/listening"
    const val PREVIEW_NIGHT_AUDIO = "preview/night_audio"
}

@Composable
fun OculiRoot(
    app: OculiApp,
    settings: UserSettings,
) {
    val scope = rememberCoroutineScope()
    val proAvailable = remember { app.currentManifest()?.proTierAvailable == true }

    if (!settings.onboardingComplete) {
        TierSelectionScreen(
            proAvailableInManifest = proAvailable,
            onTierConfirmed = { chosenTier ->
                scope.launch { app.preferences.completeOnboarding(chosenTier) }
            },
        )
        return
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val showBottomBar = currentRoute in setOf(
        StitchTab.IDENTIFY.route,
        StitchTab.MAP.route,
        StitchTab.COLLECTION.route,
        StitchTab.SETTINGS.route,
    ) || currentRoute?.startsWith("ficha/") == true

    val isNight = OculiTheme.colors.isNightMode

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    tonalElevation = if (isNight) 0.dp else 4.dp,
                ) {
                    for (tab in StitchTab.entries) {
                        val selected = currentRoute == tab.route ||
                            (tab == StitchTab.IDENTIFY && currentRoute?.startsWith("ficha/") == true)
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(StitchTab.IDENTIFY.route) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = stringResource(tab.labelRes),
                                )
                            },
                            label = {
                                Text(
                                    text = stringResource(tab.labelRes),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.surfaceContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = StitchTab.IDENTIFY.route,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(StitchTab.IDENTIFY.route) {
                PhotoIdScreen(
                    app = app,
                    settings = settings,
                    onOpenFicha = { slug -> navController.navigate("ficha/$slug") },
                    onToggleNightMode = {
                        scope.launch { app.preferences.setNightModeEnabled(!settings.nightModeEnabled) }
                    },
                    onOpenListeningPreview = { navController.navigate(OculiRoutes.PREVIEW_LISTENING) },
                )
            }
            composable(StitchTab.MAP.route) {
                MapCollectionPreviewScreen(
                    previewEnabled = settings.enableFutureSlicePreviews,
                    onEnablePreview = {
                        scope.launch { app.preferences.setEnableFutureSlicePreviews(true) }
                    },
                    onOpenCollection = {
                        navController.navigate(StitchTab.COLLECTION.route) {
                            popUpTo(StitchTab.IDENTIFY.route) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                )
            }
            composable(StitchTab.COLLECTION.route) {
                ChecklistScreen(
                    app = app,
                    onOpenFicha = { slug -> navController.navigate("ficha/$slug") },
                )
            }
            composable(StitchTab.SETTINGS.route) {
                SettingsScreen(
                    settings = settings,
                    onToggleNightMode = { enabled ->
                        scope.launch { app.preferences.setNightModeEnabled(enabled) }
                    },
                    onToggleFuturePreviews = { enabled ->
                        scope.launch { app.preferences.setEnableFutureSlicePreviews(enabled) }
                    },
                    onOpenPacks = { navController.navigate(OculiRoutes.PACKS) },
                    onOpenTier = { navController.navigate(OculiRoutes.TIER) },
                    onOpenDiagnostics = { navController.navigate(OculiRoutes.DIAGNOSTICS) },
                    onOpenMapPreview = {
                        navController.navigate(StitchTab.MAP.route) {
                            popUpTo(StitchTab.IDENTIFY.route) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onOpenListeningPreview = { navController.navigate(OculiRoutes.PREVIEW_LISTENING) },
                    onOpenNightAudioPreview = { navController.navigate(OculiRoutes.PREVIEW_NIGHT_AUDIO) },
                )
            }
            composable(OculiRoutes.PACKS) {
                CorePackScreen(
                    app = app,
                    settings = settings,
                    onBack = { navController.popBackStack() },
                )
            }
            composable(OculiRoutes.TIER) {
                TierSelectionScreen(
                    proAvailableInManifest = proAvailable,
                    initialTier = settings.selectedTier,
                    onBack = { navController.popBackStack() },
                    onTierConfirmed = { chosenTier ->
                        scope.launch { app.preferences.setSelectedTier(chosenTier) }
                        navController.popBackStack()
                    },
                )
            }
            composable(OculiRoutes.DIAGNOSTICS) {
                DiagnosticsScreen(
                    app = app,
                    settings = settings,
                    onBack = { navController.popBackStack() },
                )
            }
            composable(
                route = OculiRoutes.FICHA,
                arguments = listOf(navArgument("slug") { type = NavType.StringType }),
            ) { entry ->
                val slug = entry.arguments?.getString("slug").orEmpty()
                FichaScreen(
                    app = app,
                    slug = slug,
                    onBack = { navController.popBackStack() },
                )
            }
            composable(OculiRoutes.PREVIEW_LISTENING) {
                ListeningPreviewScreen(onBack = { navController.popBackStack() })
            }
            composable(OculiRoutes.PREVIEW_NIGHT_AUDIO) {
                NightModePreviewScreen(onExit = { navController.popBackStack() })
            }
        }
    }
}
