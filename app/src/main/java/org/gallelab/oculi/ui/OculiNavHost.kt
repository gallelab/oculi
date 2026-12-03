package org.gallelab.oculi.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlinx.coroutines.launch
import org.gallelab.oculi.OculiApp
import org.gallelab.oculi.collection.CollectionViewModel
import org.gallelab.oculi.data.UserSettings
import org.gallelab.oculi.map.OfflineMapScreen
import org.gallelab.oculi.ui.components.OculiBottomNavBar
import org.gallelab.oculi.ui.components.OculiBottomTab
import org.gallelab.oculi.ui.diagnostics.DiagnosticsScreen
import org.gallelab.oculi.ui.download.CorePackScreen
import org.gallelab.oculi.ui.ficha.ChecklistScreen
import org.gallelab.oculi.ui.ficha.FichaScreen
import org.gallelab.oculi.ui.photoid.PhotoIdScreen
import org.gallelab.oculi.ui.settings.AboutScreen
import org.gallelab.oculi.ui.settings.SettingsScreen
import org.gallelab.oculi.ui.soundid.SoundIdScreen
import org.gallelab.oculi.ui.tier.TierSelectionScreen

private object OculiRoutes {
    const val FICHA = "ficha/{slug}"
    const val PACKS = "packs"
    const val TIER = "tier"
    const val DIAGNOSTICS = "diagnostics"
    const val ABOUT = "about"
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
    val collectionViewModel = remember(app) {
        CollectionViewModel(
            sightingRepository = app.sightingRepository,
            checklistBySlugProvider = { app.checklistRepository.getAll().associateBy { it.slug } },
            eBirdExporter = app.eBirdExporter,
            darwinCoreExporter = app.darwinCoreExporter,
        )
    }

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
        OculiBottomTab.IDENTIFY.route,
        OculiBottomTab.MAP.route,
        OculiBottomTab.COLLECTION.route,
        OculiBottomTab.SETTINGS.route,
    ) || currentRoute?.startsWith("ficha/") == true

    val activeTab = when {
        currentRoute == OculiBottomTab.MAP.route -> OculiBottomTab.MAP
        currentRoute == OculiBottomTab.COLLECTION.route -> OculiBottomTab.COLLECTION
        currentRoute == OculiBottomTab.SETTINGS.route -> OculiBottomTab.SETTINGS
        else -> OculiBottomTab.IDENTIFY
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (showBottomBar) {
                OculiBottomNavBar(
                    selectedTab = activeTab,
                    onSelectTab = { tab ->
                        if (currentRoute != tab.route) {
                            navController.navigate(tab.route) {
                                popUpTo(OculiBottomTab.IDENTIFY.route) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = OculiBottomTab.IDENTIFY.route,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(OculiBottomTab.IDENTIFY.route) {
                PhotoIdScreen(
                    app = app,
                    settings = settings,
                    collectionViewModel = collectionViewModel,
                    onOpenFicha = { slug -> navController.navigate("ficha/$slug") },
                    onToggleNightMode = {
                        scope.launch { app.preferences.setNightModeEnabled(!settings.nightModeEnabled) }
                    },
                    onOpenListeningPreview = { navController.navigate(OculiRoutes.PREVIEW_LISTENING) },
                )
            }
            composable(OculiBottomTab.MAP.route) {
                OfflineMapScreen(
                    app = app,
                    settings = settings,
                    onOpenPacks = { navController.navigate(OculiRoutes.PACKS) },
                    onOpenCollection = {
                        navController.navigate(OculiBottomTab.COLLECTION.route) {
                            popUpTo(OculiBottomTab.IDENTIFY.route) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                )
            }
            composable(OculiBottomTab.COLLECTION.route) {
                ChecklistScreen(
                    app = app,
                    collectionViewModel = collectionViewModel,
                    onOpenFicha = { slug -> navController.navigate("ficha/$slug") },
                )
            }
            composable(OculiBottomTab.SETTINGS.route) {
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
                        navController.navigate(OculiBottomTab.MAP.route) {
                            popUpTo(OculiBottomTab.IDENTIFY.route) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onOpenListeningPreview = { navController.navigate(OculiRoutes.PREVIEW_LISTENING) },
                    onOpenNightAudioPreview = { navController.navigate(OculiRoutes.PREVIEW_NIGHT_AUDIO) },
                    onOpenAbout = { navController.navigate(OculiRoutes.ABOUT) },
                )
            }
            composable(OculiRoutes.ABOUT) {
                AboutScreen(
                    onBack = { navController.popBackStack() },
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
                    onSaveSighting = {
                        val sp = app.checklistRepository.findBySlug(slug)
                        collectionViewModel.addSighting(
                            org.gallelab.oculi.data.collection.SightingEntity(
                                slug = slug,
                                scientificName = sp?.scientificName ?: slug,
                                commonNameEs = sp?.commonNameEs ?: slug,
                                commonNameEn = sp?.commonNameEn ?: slug,
                                taxonGroup = sp?.taxonGroup?.key ?: "plant",
                                locationName = "Valle del Cauca",
                                observedAtEpochMs = System.currentTimeMillis(),
                                modality = "photo",
                                confidence = 0.5f,
                                tierUsed = settings.selectedTier.id,
                            ),
                        )
                    },
                )
            }
            composable(OculiRoutes.PREVIEW_LISTENING) {
                SoundIdScreen(
                    app = app,
                    settings = settings,
                    collectionViewModel = collectionViewModel,
                    onOpenFicha = { slug -> navController.navigate("ficha/$slug") },
                    onToggleNightMode = {
                        scope.launch { app.preferences.setNightModeEnabled(!settings.nightModeEnabled) }
                    },
                    onBack = { navController.popBackStack() },
                )
            }
            composable(OculiRoutes.PREVIEW_NIGHT_AUDIO) {
                LaunchedEffect(Unit) {
                    if (!settings.nightModeEnabled) {
                        app.preferences.setNightModeEnabled(true)
                    }
                }
                SoundIdScreen(
                    app = app,
                    settings = settings,
                    collectionViewModel = collectionViewModel,
                    onOpenFicha = { slug -> navController.navigate("ficha/$slug") },
                    onToggleNightMode = {
                        scope.launch { app.preferences.setNightModeEnabled(!settings.nightModeEnabled) }
                    },
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}
