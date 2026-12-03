package org.gallelab.oculi.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.gallelab.oculi.download.ModelTier
import org.gallelab.oculi.ml.ExecutionProviderMode

private val Context.oculiDataStore: DataStore<Preferences> by preferencesDataStore(name = "oculi_prefs")

data class UserSettings(
    val onboardingComplete: Boolean = false,
    val selectedTier: ModelTier = ModelTier.BASIC,
    val preferredEp: ExecutionProviderMode = ExecutionProviderMode.XNNPACK,
    val wifiOnlyDownloads: Boolean = true,
    val nightModeEnabled: Boolean = false,
    val enableFutureSlicePreviews: Boolean = false,
)

class AppPreferences(private val context: Context) {
    private object Keys {
        val ONBOARDING_COMPLETE = booleanPreferencesKey("onboarding_complete")
        val SELECTED_TIER = stringPreferencesKey("selected_tier")
        val PREFERRED_EP = stringPreferencesKey("preferred_ep")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only_downloads")
        val NIGHT_MODE = booleanPreferencesKey("night_mode_enabled")
        val FUTURE_PREVIEWS = booleanPreferencesKey("enable_future_slice_previews")
    }

    val settingsFlow: Flow<UserSettings> = context.oculiDataStore.data.map { prefs ->
        UserSettings(
            onboardingComplete = prefs[Keys.ONBOARDING_COMPLETE] ?: false,
            selectedTier = ModelTier.fromId(prefs[Keys.SELECTED_TIER] ?: ModelTier.BASIC.id),
            preferredEp = ExecutionProviderMode.fromName(prefs[Keys.PREFERRED_EP]),
            wifiOnlyDownloads = prefs[Keys.WIFI_ONLY] ?: true,
            nightModeEnabled = prefs[Keys.NIGHT_MODE] ?: false,
            enableFutureSlicePreviews = prefs[Keys.FUTURE_PREVIEWS] ?: false,
        )
    }

    suspend fun completeOnboarding(tier: ModelTier) {
        context.oculiDataStore.edit { prefs ->
            prefs[Keys.ONBOARDING_COMPLETE] = true
            prefs[Keys.SELECTED_TIER] = tier.id
        }
    }

    suspend fun setSelectedTier(tier: ModelTier) {
        context.oculiDataStore.edit { prefs ->
            prefs[Keys.SELECTED_TIER] = tier.id
        }
    }

    suspend fun setPreferredEp(mode: ExecutionProviderMode) {
        context.oculiDataStore.edit { prefs ->
            prefs[Keys.PREFERRED_EP] = mode.name
        }
    }

    suspend fun setWifiOnlyDownloads(wifiOnly: Boolean) {
        context.oculiDataStore.edit { prefs ->
            prefs[Keys.WIFI_ONLY] = wifiOnly
        }
    }

    suspend fun setNightModeEnabled(enabled: Boolean) {
        context.oculiDataStore.edit { prefs ->
            prefs[Keys.NIGHT_MODE] = enabled
        }
    }

    suspend fun setEnableFutureSlicePreviews(enabled: Boolean) {
        context.oculiDataStore.edit { prefs ->
            prefs[Keys.FUTURE_PREVIEWS] = enabled
        }
    }
}
