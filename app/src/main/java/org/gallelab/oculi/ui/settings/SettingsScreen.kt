package org.gallelab.oculi.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.gallelab.oculi.BuildConfig
import org.gallelab.oculi.R
import org.gallelab.oculi.data.UserSettings
import org.gallelab.oculi.ui.components.OfflinePill
import org.gallelab.oculi.ui.theme.OculiRadii
import org.gallelab.oculi.ui.theme.OculiSpacing
import org.gallelab.oculi.ui.theme.OculiTheme

@Composable
fun SettingsScreen(
    settings: UserSettings,
    onToggleNightMode: (Boolean) -> Unit,
    onToggleFuturePreviews: (Boolean) -> Unit,
    onOpenPacks: () -> Unit,
    onOpenTier: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenMapPreview: () -> Unit,
    onOpenListeningPreview: () -> Unit,
    onOpenNightAudioPreview: () -> Unit,
    onOpenAbout: () -> Unit = {},
) {
    val isNight = OculiTheme.colors.isNightMode
    val cardBorder = if (isNight) BorderStroke(1.dp, OculiTheme.colors.nightBorder) else null

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(OculiSpacing.PageMargin),
        verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterMd),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            OfflinePill()
        }

        // Section: Appearance & Field
        SectionLabel(stringResource(R.string.settings_section_field))
        Surface(
            shape = OculiRadii.Lg,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            shadowElevation = if (isNight) 0.dp else 2.dp,
            border = cardBorder,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(OculiSpacing.GutterMd),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterMd),
            ) {
                Icon(
                    imageVector = Icons.Filled.DarkMode,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.settings_night_mode_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.settings_night_mode_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = settings.nightModeEnabled,
                    onCheckedChange = onToggleNightMode,
                )
            }
        }

        // Section: Offline Data & Models (Slice 1 destinations)
        SectionLabel(stringResource(R.string.settings_section_models))
        Column(verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm)) {
            SettingsNavRow(
                icon = Icons.Filled.CloudDownload,
                title = stringResource(R.string.packs_title),
                subtitle = stringResource(R.string.settings_packs_subtitle, settings.selectedTier.displayName),
                onClick = onOpenPacks,
                border = cardBorder,
            )
            SettingsNavRow(
                icon = Icons.Filled.Memory,
                title = stringResource(R.string.settings_tier_title),
                subtitle = stringResource(R.string.settings_tier_subtitle, settings.selectedTier.displayName),
                onClick = onOpenTier,
                border = cardBorder,
            )
            SettingsNavRow(
                icon = Icons.Filled.Build,
                title = stringResource(R.string.diag_title),
                subtitle = stringResource(R.string.settings_diag_subtitle),
                onClick = onOpenDiagnostics,
                border = cardBorder,
            )
        }

        // Section: Future-Slice UI Previews behind flag
        SectionLabel(stringResource(R.string.settings_section_previews))
        Surface(
            shape = OculiRadii.Lg,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            shadowElevation = if (isNight) 0.dp else 2.dp,
            border = cardBorder,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(OculiSpacing.GutterMd),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterMd),
            ) {
                Icon(
                    imageVector = Icons.Filled.Science,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.settings_previews_toggle_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.settings_previews_toggle_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = settings.enableFutureSlicePreviews,
                    onCheckedChange = onToggleFuturePreviews,
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm)) {
            SettingsNavRow(
                icon = Icons.Filled.GraphicEq,
                title = "Identificador de audio (Perch)",
                subtitle = "Escuchar aves, ranas e insectos offline",
                onClick = onOpenListeningPreview,
                border = cardBorder,
            )
            SettingsNavRow(
                icon = Icons.Filled.NightsStay,
                title = "Modo noche · Audio",
                subtitle = "Pantalla OLED roja + micrófono continuo",
                onClick = onOpenNightAudioPreview,
                border = cardBorder,
            )
        }

        if (settings.enableFutureSlicePreviews) {
            Column(verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm)) {
                SettingsNavRow(
                    icon = Icons.Filled.Map,
                    title = stringResource(R.string.settings_preview_map),
                    subtitle = stringResource(R.string.preview_badge),
                    onClick = onOpenMapPreview,
                    border = cardBorder,
                )
            }
        }

        SettingsNavRow(
            icon = Icons.Filled.Info,
            title = stringResource(R.string.settings_about_title),
            subtitle = "${stringResource(R.string.settings_about_subtitle)} · v${BuildConfig.VERSION_NAME}",
            onClick = onOpenAbout,
            border = cardBorder,
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = OculiSpacing.GutterXs),
    )
}

@Composable
private fun SettingsNavRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    border: BorderStroke?,
) {
    val isNight = OculiTheme.colors.isNightMode
    Surface(
        onClick = onClick,
        shape = OculiRadii.Lg,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shadowElevation = if (isNight) 0.dp else 2.dp,
        border = border,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(OculiSpacing.GutterMd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterMd),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}
