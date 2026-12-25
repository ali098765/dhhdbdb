package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AppSettings
import com.example.model.SubtitleFontSize
import com.example.model.VoiceCatalog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.sadaDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "sada_arabi_settings",
)

class AppSettingsRepository(private val context: Context) {

    private object Keys {
        val API_KEY_CIPHER = stringPreferencesKey("api_key_cipher")
        val API_KEY_IV = stringPreferencesKey("api_key_iv")
        val API_KEY_FALLBACK = stringPreferencesKey("api_key_local")
        val SUBTITLE_ENABLED = booleanPreferencesKey("subtitle_enabled")
        val DUBBING_ENABLED = booleanPreferencesKey("dubbing_enabled")
        val OVERLAY_TRANSPARENT = booleanPreferencesKey("overlay_transparent")
        val FONT_SIZE = stringPreferencesKey("subtitle_font_size")
        val SELECTED_VOICE = stringPreferencesKey("selected_voice_id")
        val OVERLAY_X = intPreferencesKey("overlay_x")
        val OVERLAY_Y = intPreferencesKey("overlay_y")
    }

    val settingsFlow: Flow<AppSettings> = context.sadaDataStore.data
        .catch { err ->
            if (err is IOException) emit(emptyPreferences()) else throw err
        }
        .map { prefs ->
            val cipher = prefs[Keys.API_KEY_CIPHER].orEmpty()
            val iv = prefs[Keys.API_KEY_IV].orEmpty()
            val fallback = prefs[Keys.API_KEY_FALLBACK].orEmpty()
            val apiKey = if (cipher.isNotEmpty() && iv.isNotEmpty()) {
                CryptoBox.decrypt(cipher, iv)
            } else {
                fallback
            }
            val fontSize = prefs[Keys.FONT_SIZE]
                ?.let { raw -> SubtitleFontSize.entries.firstOrNull { it.name == raw } }
                ?: SubtitleFontSize.MEDIUM

            AppSettings(
                apiKey = apiKey,
                subtitleEnabled = prefs[Keys.SUBTITLE_ENABLED] ?: true,
                dubbingEnabled = prefs[Keys.DUBBING_ENABLED] ?: true,
                overlayTransparent = prefs[Keys.OVERLAY_TRANSPARENT] ?: false,
                subtitleFontSize = fontSize,
                selectedVoiceId = prefs[Keys.SELECTED_VOICE] ?: VoiceCatalog.defaultVoice.id,
                overlayX = prefs[Keys.OVERLAY_X] ?: 0,
                overlayY = prefs[Keys.OVERLAY_Y] ?: AppSettings.UNSET_OVERLAY_Y,
            )
        }

    suspend fun getCurrentSettings(): AppSettings = settingsFlow.first()

    suspend fun saveApiKey(rawKey: String) {
        val cleaned = rawKey.trim()
        context.sadaDataStore.edit { prefs ->
            if (cleaned.isEmpty()) {
                prefs.remove(Keys.API_KEY_CIPHER)
                prefs.remove(Keys.API_KEY_IV)
                prefs.remove(Keys.API_KEY_FALLBACK)
            } else {
                val encrypted = CryptoBox.encrypt(cleaned)
                if (encrypted != null) {
                    prefs[Keys.API_KEY_CIPHER] = encrypted.cipherTextBase64
                    prefs[Keys.API_KEY_IV] = encrypted.ivBase64
                    prefs.remove(Keys.API_KEY_FALLBACK)
                } else {
                    prefs[Keys.API_KEY_FALLBACK] = cleaned
                    prefs.remove(Keys.API_KEY_CIPHER)
                    prefs.remove(Keys.API_KEY_IV)
                }
            }
        }
    }

    suspend fun setSubtitleEnabled(enabled: Boolean) {
        context.sadaDataStore.edit { it[Keys.SUBTITLE_ENABLED] = enabled }
    }

    suspend fun setDubbingEnabled(enabled: Boolean) {
        context.sadaDataStore.edit { it[Keys.DUBBING_ENABLED] = enabled }
    }

    suspend fun setOverlayTransparent(transparent: Boolean) {
        context.sadaDataStore.edit { it[Keys.OVERLAY_TRANSPARENT] = transparent }
    }

    suspend fun setSubtitleFontSize(size: SubtitleFontSize) {
        context.sadaDataStore.edit { it[Keys.FONT_SIZE] = size.name }
    }

    suspend fun setSelectedVoice(voiceId: String) {
        context.sadaDataStore.edit { it[Keys.SELECTED_VOICE] = voiceId }
    }

    suspend fun saveOverlayPosition(x: Int, y: Int) {
        context.sadaDataStore.edit {
            it[Keys.OVERLAY_X] = x
            it[Keys.OVERLAY_Y] = y
        }
    }

    suspend fun resetOverlayPosition() {
        context.sadaDataStore.edit {
            it[Keys.OVERLAY_X] = 0
            it[Keys.OVERLAY_Y] = AppSettings.UNSET_OVERLAY_Y
        }
    }
}
