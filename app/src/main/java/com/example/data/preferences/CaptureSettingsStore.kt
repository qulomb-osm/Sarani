package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.captureSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "streetmapper_capture_settings"
)

enum class ResolutionPreset(val label: String, val maxWidth: Int, val maxHeight: Int) {
    COMPACT_HD("1280×720 (Compact)", 1280, 720),
    BALANCED_HD("1600×900 (Balanced)", 1600, 900),
    FULL_HD("1920×1080 (High Detail)", 1920, 1080);

    companion object {
        fun fromName(name: String?): ResolutionPreset =
            entries.firstOrNull { it.name == name } ?: COMPACT_HD
    }
}

data class CaptureSettings(
    val triggerDistanceMeters: Float = 7.0f,
    val jpegQuality: Int = 65,
    val resolutionPreset: ResolutionPreset = ResolutionPreset.COMPACT_HD,
    val stationaryThresholdMps: Float = 0.5f,
    val antiBlurEnabled: Boolean = true,
    val mapFileLocalPath: String? = null,
    val mapFileDisplayName: String? = null
)

class CaptureSettingsStore(private val context: Context) {

    private object Keys {
        val TRIGGER_DISTANCE = floatPreferencesKey("trigger_distance_meters")
        val JPEG_QUALITY = intPreferencesKey("jpeg_quality")
        val RESOLUTION_PRESET = stringPreferencesKey("resolution_preset")
        val ANTI_BLUR_ENABLED = booleanPreferencesKey("anti_blur_enabled")
        val MAP_FILE_PATH = stringPreferencesKey("mapsforge_map_local_path")
        val MAP_FILE_NAME = stringPreferencesKey("mapsforge_map_display_name")
    }

    val settingsFlow: Flow<CaptureSettings> = context.captureSettingsDataStore.data.map { prefs ->
        CaptureSettings(
            triggerDistanceMeters = prefs[Keys.TRIGGER_DISTANCE] ?: 7.0f,
            jpegQuality = (prefs[Keys.JPEG_QUALITY] ?: 65).coerceIn(50, 90),
            resolutionPreset = ResolutionPreset.fromName(prefs[Keys.RESOLUTION_PRESET]),
            stationaryThresholdMps = 0.5f,
            antiBlurEnabled = prefs[Keys.ANTI_BLUR_ENABLED] ?: true,
            mapFileLocalPath = prefs[Keys.MAP_FILE_PATH],
            mapFileDisplayName = prefs[Keys.MAP_FILE_NAME]
        )
    }

    suspend fun updateTriggerDistance(meters: Float) {
        context.captureSettingsDataStore.edit { prefs ->
            prefs[Keys.TRIGGER_DISTANCE] = meters.coerceIn(3.0f, 30.0f)
        }
    }

    suspend fun updateJpegQuality(quality: Int) {
        context.captureSettingsDataStore.edit { prefs ->
            prefs[Keys.JPEG_QUALITY] = quality.coerceIn(50, 90)
        }
    }

    suspend fun updateResolutionPreset(preset: ResolutionPreset) {
        context.captureSettingsDataStore.edit { prefs ->
            prefs[Keys.RESOLUTION_PRESET] = preset.name
        }
    }

    suspend fun updateAntiBlurEnabled(enabled: Boolean) {
        context.captureSettingsDataStore.edit { prefs ->
            prefs[Keys.ANTI_BLUR_ENABLED] = enabled
        }
    }

    suspend fun updateMapFile(localPath: String?, displayName: String?) {
        context.captureSettingsDataStore.edit { prefs ->
            if (localPath == null) {
                prefs.remove(Keys.MAP_FILE_PATH)
                prefs.remove(Keys.MAP_FILE_NAME)
            } else {
                prefs[Keys.MAP_FILE_PATH] = localPath
                prefs[Keys.MAP_FILE_NAME] = displayName ?: "offline_map.map"
            }
        }
    }
}
