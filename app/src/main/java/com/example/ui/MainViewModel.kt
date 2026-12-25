package com.example.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.audio.AudioDubbingPlayer
import com.example.data.AppSettingsRepository
import com.example.data.GeminiApiClient
import com.example.data.GeminiResult
import com.example.data.LiveSessionBus
import com.example.model.AppSettings
import com.example.model.DubbingVoice
import com.example.model.LiveSessionState
import com.example.model.SubtitleFontSize
import com.example.model.VoiceGender
import com.example.overlay.SubtitleOverlayManager
import com.example.service.AudioCaptureTranslationService
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class AppTab {
    HOME,
    VOICES,
    SETTINGS,
}

enum class ConnectionCheckState {
    IDLE,
    CHECKING,
    SUCCESS,
    ERROR,
}

data class PermissionStatus(
    val hasOverlay: Boolean = false,
    val hasAudioCapturePermission: Boolean = false,
    val hasNotificationPermission: Boolean = true,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext: Context = application.applicationContext
    private val settingsRepository = AppSettingsRepository(appContext)
    private val previewPlayer = AudioDubbingPlayer(appContext)

    private val demoOverlayManager = SubtitleOverlayManager(
        context = appContext,
        onCloseClicked = {
            LiveSessionBus.setDemoOverlayVisible(false)
        },
        onTransparencyToggled = { transparent ->
            viewModelScope.launch {
                settingsRepository.setOverlayTransparent(transparent)
            }
        },
        onPositionSaved = { x, y ->
            viewModelScope.launch {
                settingsRepository.saveOverlayPosition(x, y)
            }
        },
    )

    val settings: StateFlow<AppSettings> = settingsRepository.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AppSettings(),
        )

    val sessionState: StateFlow<LiveSessionState> = LiveSessionBus.state

    private val _selectedTab = MutableStateFlow(AppTab.HOME)
    val selectedTab: StateFlow<AppTab> = _selectedTab.asStateFlow()

    private val _permissions = MutableStateFlow(readPermissions())
    val permissions: StateFlow<PermissionStatus> = _permissions.asStateFlow()

    private val _previewingVoiceId = MutableStateFlow<String?>(null)
    val previewingVoiceId: StateFlow<String?> = _previewingVoiceId.asStateFlow()

    private val _loadingVoiceId = MutableStateFlow<String?>(null)
    val loadingVoiceId: StateFlow<String?> = _loadingVoiceId.asStateFlow()

    private val _connectionState = MutableStateFlow(ConnectionCheckState.IDLE)
    val connectionState: StateFlow<ConnectionCheckState> = _connectionState.asStateFlow()

    private val _connectionMessage = MutableStateFlow<String?>(null)
    val connectionMessage: StateFlow<String?> = _connectionMessage.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    private var previewJob: Job? = null

    init {
        viewModelScope.launch {
            settings.collectLatest { updated ->
                if (demoOverlayManager.isShowing) {
                    demoOverlayManager.updateSettings(updated)
                }
            }
        }
    }

    fun selectTab(tab: AppTab) {
        _selectedTab.value = tab
    }

    fun refreshPermissions() {
        _permissions.value = readPermissions()
    }

    private fun readPermissions(): PermissionStatus {
        val overlay = Settings.canDrawOverlays(appContext)
        val audioPerm = ContextCompat.checkSelfPermission(
            appContext,
            android.Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        val notifPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                android.Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return PermissionStatus(
            hasOverlay = overlay,
            hasAudioCapturePermission = audioPerm,
            hasNotificationPermission = notifPerm,
        )
    }

    fun setSubtitleEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setSubtitleEnabled(enabled) }
    }

    fun setDubbingEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setDubbingEnabled(enabled) }
    }

    fun setOverlayTransparent(transparent: Boolean) {
        viewModelScope.launch { settingsRepository.setOverlayTransparent(transparent) }
    }

    fun toggleOverlayTransparent() {
        val next = !settings.value.overlayTransparent
        setOverlayTransparent(next)
    }

    fun setSubtitleFontSize(size: SubtitleFontSize) {
        viewModelScope.launch { settingsRepository.setSubtitleFontSize(size) }
    }

    fun selectVoice(voiceId: String) {
        viewModelScope.launch { settingsRepository.setSelectedVoice(voiceId) }
    }

    fun saveApiKey(rawKey: String) {
        viewModelScope.launch {
            GeminiApiClient.clearModelCache()
            settingsRepository.saveApiKey(rawKey)
            _connectionState.value = ConnectionCheckState.IDLE
            _connectionMessage.value = null
            if (rawKey.isBlank()) {
                _snackbarEvents.emit(appContext.getString(R.string.key_cleared_msg))
            } else {
                _snackbarEvents.emit(appContext.getString(R.string.key_saved_msg))
            }
        }
    }

    fun testApiKey(candidateKey: String) {
        val key = candidateKey.trim().ifEmpty { settings.value.apiKey.trim() }
        if (key.isEmpty()) {
            _connectionState.value = ConnectionCheckState.ERROR
            _connectionMessage.value = appContext.getString(R.string.key_empty_error)
            return
        }
        viewModelScope.launch {
            _connectionState.value = ConnectionCheckState.CHECKING
            _connectionMessage.value = null
            when (val result = GeminiApiClient.testConnection(key)) {
                is GeminiResult.Success -> {
                    settingsRepository.saveApiKey(key)
                    val resolved = result.data
                    val details = buildString {
                        append(appContext.getString(R.string.key_test_ok))
                        append("\nالترجمة: ")
                        append(resolved.translationModel)
                        if (resolved.ttsModel != null) {
                            append(" • الصوت: ")
                            append(resolved.ttsModel)
                        } else {
                            append(" • الصوت: صوت النظام المحلي")
                        }
                    }
                    _connectionState.value = ConnectionCheckState.SUCCESS
                    _connectionMessage.value = details
                }
                is GeminiResult.Error -> {
                    _connectionState.value = ConnectionCheckState.ERROR
                    _connectionMessage.value = result.messageAr
                }
            }
        }
    }

    fun resetOverlayPosition() {
        viewModelScope.launch {
            settingsRepository.resetOverlayPosition()
            demoOverlayManager.resetPosition()
            _snackbarEvents.emit(appContext.getString(R.string.position_reset_msg))
        }
    }

    fun toggleVoicePreview(voice: DubbingVoice) {
        if (_previewingVoiceId.value == voice.id || _loadingVoiceId.value == voice.id) {
            stopVoicePreview()
            return
        }

        val apiKey = settings.value.apiKey.trim()
        previewJob?.cancel()
        previewPlayer.stopCurrentPlayback()

        previewJob = viewModelScope.launch {
            if (apiKey.isEmpty()) {
                // Friendly fallback so preview button always responds cleanly even before key entry
                _loadingVoiceId.value = null
                _previewingVoiceId.value = voice.id
                _snackbarEvents.emit(appContext.getString(R.string.voice_preview_needs_key))
                val playedLocal = previewPlayer.speakFallbackArabic(
                    text = voice.samplePhrase,
                    preferFemale = voice.gender == VoiceGender.FEMALE,
                )
                if (playedLocal) {
                    _snackbarEvents.emit(appContext.getString(R.string.voice_preview_fallback))
                }
                _previewingVoiceId.value = null
                return@launch
            }

            _loadingVoiceId.value = voice.id
            val result = GeminiApiClient.synthesizeArabicSpeech(
                apiKey = apiKey,
                text = voice.samplePhrase,
                voiceApiName = voice.apiVoiceName,
                cacheKey = "preview_${voice.id}",
            )
            _loadingVoiceId.value = null

            when (result) {
                is GeminiResult.Success -> {
                    _previewingVoiceId.value = voice.id
                    previewPlayer.playPcm(result.data)
                    _previewingVoiceId.value = null
                }
                is GeminiResult.Error -> {
                    _previewingVoiceId.value = voice.id
                    val fallbackOk = previewPlayer.speakFallbackArabic(
                        text = voice.samplePhrase,
                        preferFemale = voice.gender == VoiceGender.FEMALE,
                    )
                    if (fallbackOk) {
                        _snackbarEvents.emit(appContext.getString(R.string.voice_preview_fallback))
                    } else {
                        _snackbarEvents.emit(result.messageAr)
                    }
                    _previewingVoiceId.value = null
                }
            }
        }
    }

    fun stopVoicePreview() {
        previewJob?.cancel()
        previewJob = null
        previewPlayer.stopCurrentPlayback()
        _loadingVoiceId.value = null
        _previewingVoiceId.value = null
    }

    fun toggleDemoOverlay(sampleLine: String): Boolean {
        if (demoOverlayManager.isShowing) {
            demoOverlayManager.hide()
            LiveSessionBus.setDemoOverlayVisible(false)
            return true
        }
        if (!demoOverlayManager.canDrawOverlay()) {
            viewModelScope.launch {
                _snackbarEvents.emit(appContext.getString(R.string.toast_overlay_permission_needed))
            }
            return false
        }
        demoOverlayManager.show(settings.value, initialText = sampleLine)
        LiveSessionBus.setDemoOverlayVisible(true)
        return true
    }

    fun pushDemoLineToOverlay(line: String) {
        if (demoOverlayManager.isShowing) {
            demoOverlayManager.appendTranslatedText(line)
        }
    }

    fun startCaptureService(resultCode: Int, data: Intent) {
        demoOverlayManager.hide()
        LiveSessionBus.setDemoOverlayVisible(false)
        val startIntent = AudioCaptureTranslationService.createStartIntent(appContext, resultCode, data)
        ContextCompat.startForegroundService(appContext, startIntent)
        viewModelScope.launch {
            _snackbarEvents.emit(appContext.getString(R.string.toast_service_started))
        }
    }

    fun stopCaptureService() {
        val stopIntent = AudioCaptureTranslationService.createStopIntent(appContext)
        appContext.startService(stopIntent)
        viewModelScope.launch {
            _snackbarEvents.emit(appContext.getString(R.string.toast_service_stopped))
        }
    }

    fun emitMessage(message: String) {
        viewModelScope.launch { _snackbarEvents.emit(message) }
    }

    override fun onCleared() {
        previewJob?.cancel()
        previewPlayer.release()
        demoOverlayManager.hide()
        super.onCleared()
    }
}
