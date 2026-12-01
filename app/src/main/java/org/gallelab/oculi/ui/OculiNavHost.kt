package org.gallelab.oculi.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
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
import org.gallelab.oculi.ui.tier.TierSelectionScreen

private enum class TopTab(
    val route: String,
    val labelRes: Int,
    val icon: ImageVector,
) {
    PHOTO_ID("photo_id", R.string.nav_photo_id, Icons.Filled.CameraAlt),
    GUIDE("guide", R.string.nav_guide, Icons.Filled.MenuBook),
    PACKS("packs", R.string.nav_packs, Icons.Filled.CloudDownload),
    DIAGNOSTICS("diagnostics", R.string.nav_diagnostics, Icons.Filled.Build),
}

@Composable
fun OculiRoot(app: OculiApp) {
    val settings by app.preferences.settingsFlow.collectAsState(initial = UserSettings())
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

    Scaffold(
        bottomBar = {
            if (currentRoute?.startsWith("ficha/") != true) {
                NavigationBar {
                    for (tab in TopTab.entries) {
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(TopTab.PHOTO_ID.route) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = stringResource(tab.labelRes)) },
                            label = { Text(stringResource(tab.labelRes)) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = TopTab.PHOTO_ID.route,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(TopTab.PHOTO_ID.route) {
                PhotoIdScreen(
                    app = app,
                    settings = settings,
                    onOpenFicha = { slug -> navController.navigate("ficha/$slug") },
                )
            }
            composable(TopTab.GUIDE.route) {
                ChecklistScreen(
                    app = app,
                    onOpenFicha = { slug -> navController.navigate("ficha/$slug") },
                )
            }
            composable(TopTab.PACKS.route) {
                CorePackScreen(app = app, settings = settings)
            }
            composable(TopTab.DIAGNOSTICS.route) {
                DiagnosticsScreen(app = app, settings = settings)
            }
            composable(
                route = "ficha/{slug}",
                arguments = listOf(navArgument("slug") { type = NavType.StringType }),
            ) { entry ->
                val slug = entry.arguments?.getString("slug").orEmpty()
                FichaScreen(
                    app = app,
                    slug = slug,
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}
