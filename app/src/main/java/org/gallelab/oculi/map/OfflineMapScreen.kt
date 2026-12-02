package org.gallelab.oculi.map

import android.content.Context
import android.os.Bundle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.gallelab.oculi.OculiApp
import org.gallelab.oculi.R
import org.gallelab.oculi.data.UserSettings
import org.gallelab.oculi.data.collection.SightingEntity
import org.gallelab.oculi.ui.components.OfflinePill
import org.gallelab.oculi.ui.theme.OculiMonoStyle
import org.gallelab.oculi.ui.theme.OculiRadii
import org.gallelab.oculi.ui.theme.OculiSpacing
import org.gallelab.oculi.ui.theme.OculiTheme
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import java.io.File

private const val CALI_LAT = 3.4516
private const val CALI_LON = -76.5320

private val VALLE_BOUNDS = LatLngBounds.from(3.90, -76.35, 3.15, -77.00)

@Composable
fun OfflineMapScreen(
    app: OculiApp,
    settings: UserSettings,
    onOpenPacks: () -> Unit,
    onOpenCollection: () -> Unit,
) {
    val context = LocalContext.current
    val sightings by app.sightingRepository.observeAll().collectAsState(initial = emptyList())
    val manifest = remember { app.currentManifest() }
    val pmtilesFile = remember(manifest) {
        manifest?.let { app.corePackManager.resolveById(it, "offline_map_pmtiles") }
    }
    val styleTarGz = remember(manifest) {
        manifest?.let { app.corePackManager.resolveById(it, "offline_map_styles_glyphs_sprites") }
    }

    val mapAssetsDir = remember { File(context.noBackupFilesDir, "map_assets") }
    var assetsExtracted by remember { mutableStateOf(false) }

    LaunchedEffect(styleTarGz) {
        if (styleTarGz != null && styleTarGz.exists()) {
            assetsExtracted = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                MapStyleAssetsExtractor.ensureExtracted(styleTarGz, mapAssetsDir)
            }
        }
    }

    val isNight = settings.nightModeEnabled || OculiTheme.colors.isNightMode
    val cardBorder = if (isNight) BorderStroke(1.dp, OculiTheme.colors.nightBorder) else null

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            if (pmtilesFile != null && pmtilesFile.exists()) {
                val styleJson = remember(pmtilesFile, assetsExtracted, sightings, isNight) {
                    OfflineMapStyleBuilder.buildStyleJson(
                        pmtilesFile = pmtilesFile,
                        assetsDir = mapAssetsDir,
                        sightings = sightings,
                        nightMode = isNight,
                    )
                }
                val latestLatLon = sightings.firstOrNull()?.let { s ->
                    (s.latitude ?: CALI_LAT) to (s.longitude ?: CALI_LON)
                }
                MapLibreOfflineMapView(
                    context = context,
                    styleJson = styleJson,
                    focusLatLon = latestLatLon,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                // Graceful empty state until Core Pack PMTiles is downloaded
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(OculiSpacing.GutterLg),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = stringResource(R.string.map_missing_pmtiles_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.map_missing_pmtiles_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = OculiSpacing.GutterXs),
                    )
                    Button(
                        onClick = onOpenPacks,
                        modifier = Modifier.padding(top = OculiSpacing.GutterMd),
                    ) {
                        Text(text = stringResource(R.string.map_download_pack_cta))
                    }
                }
            }

            // Persistent Top-Bar Offline Pill & OSM attribution
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(OculiSpacing.GutterMd),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = OculiRadii.Pill,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .padding(end = OculiSpacing.GutterSm),
                ) {
                    Text(
                        text = "© OpenStreetMap contributors",
                        style = OculiMonoStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                OfflinePill()
            }
        }

        // Bottom summary card
        Surface(
            shape = OculiRadii.SheetTop,
            color = MaterialTheme.colorScheme.surface,
            border = cardBorder,
            shadowElevation = if (isNight) 0.dp else 8.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(OculiSpacing.GutterLg),
                verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = OculiSpacing.GutterSm),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.map_offline_title),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.map_sightings_pinned, sightings.size),
                            style = OculiMonoStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenCollection,
                        shape = OculiRadii.Pill,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.primary,
                        ),
                    ) {
                        Text(text = stringResource(R.string.map_open_collection))
                    }
                }
            }
        }
    }
}

@Composable
private fun MapLibreOfflineMapView(
    context: Context,
    styleJson: String,
    focusLatLon: Pair<Double, Double>? = null,
    modifier: Modifier = Modifier,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val mapView = remember {
        MapLibre.getInstance(context.applicationContext)
        val options = MapLibreMapOptions.createFromAttributes(context).textureMode(true)
        MapView(context, options).apply {
            onCreate(Bundle())
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    AndroidView(
        factory = {
            mapView.apply {
                getMapAsync { map ->
                    map.uiSettings.isAttributionEnabled = false
                    map.uiSettings.isLogoEnabled = true
                    map.setLatLngBoundsForCameraTarget(VALLE_BOUNDS)
                    val targetLat = focusLatLon?.first ?: CALI_LAT
                    val targetLon = focusLatLon?.second ?: CALI_LON
                    val zoom = if (focusLatLon != null) 13.5 else 10.5
                    map.cameraPosition = CameraPosition.Builder()
                        .target(LatLng(targetLat, targetLon))
                        .zoom(zoom)
                        .build()
                    if (tag != styleJson) {
                        tag = styleJson
                        map.setStyle(Style.Builder().fromJson(styleJson))
                    }
                }
            }
        },
        update = { mv ->
            if (mv.tag != styleJson) {
                mv.tag = styleJson
                mv.post {
                    mv.getMapAsync { map ->
                        map.setStyle(Style.Builder().fromJson(styleJson)) { _ ->
                            if (focusLatLon != null) {
                                map.moveCamera(
                                    org.maplibre.android.camera.CameraUpdateFactory.newLatLngZoom(
                                        LatLng(focusLatLon.first, focusLatLon.second),
                                        13.5,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        },
        onRelease = { mv ->
            mv.onPause()
            mv.onStop()
            mv.onDestroy()
        },
        modifier = modifier,
    )
}
