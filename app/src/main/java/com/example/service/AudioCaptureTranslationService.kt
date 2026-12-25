package com.example.service

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.content.IntentCompat
import com.example.MainActivity
import com.example.R
import com.example.audio.AudioDubbingPlayer
import com.example.data.AppSettingsRepository
import com.example.data.GeminiApiClient
import com.example.data.GeminiResult
import com.example.data.LiveSessionBus
import com.example.data.PcmWavUtil
import com.example.model.AppSettings
import com.example.model.ServiceStatus
import com.example.model.VoiceGender
import com.example.overlay.SubtitleOverlayManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream

/**
 * Foreground service capturing internal system audio ONLY (via AudioPlaybackCapture API — never microphone),
 * translating spoken phrases into Netflix-style simplified Arabic via Gemini, showing them in the
 * 2-line locked floating overlay, and dubbing them aloud at fixed 1.0x speed while preserving original video volume.
 */
class AudioCaptureTranslationService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var settingsRepository: AppSettingsRepository
    private lateinit var dubbingPlayer: AudioDubbingPlayer
    private lateinit var overlayManager: SubtitleOverlayManager

    private var mediaProjection: MediaProjection? = null
    private var audioRecord: AudioRecord? = null
    private var pipelineJob: Job? = null
    private var settingsJob: Job? = null

    @Volatile
    private var currentSettings: AppSettings = AppSettings()

    private val translationChannel = Channel<ByteArray>(capacity = 4)
    private val dubbingChannel = Channel<String>(capacity = 4)
    private val contextLines = ArrayDeque<String>()

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            stopPipelineAndSelf()
        }
    }

    override fun onCreate() {
        super.onCreate()
        settingsRepository = AppSettingsRepository(applicationContext)
        dubbingPlayer = AudioDubbingPlayer(applicationContext)
        overlayManager = SubtitleOverlayManager(
            context = applicationContext,
            onCloseClicked = {
                serviceScope.launch {
                    settingsRepository.setSubtitleEnabled(false)
                    Toast.makeText(
                        applicationContext,
                        R.string.toast_overlay_hidden,
                        Toast.LENGTH_SHORT,
                    ).show()
                    if (!currentSettings.dubbingEnabled) {
                        stopPipelineAndSelf()
                    }
                }
            },
            onTransparencyToggled = { transparent ->
                serviceScope.launch {
                    settingsRepository.setOverlayTransparent(transparent)
                }
            },
            onPositionSaved = { x, y ->
                serviceScope.launch {
                    settingsRepository.saveOverlayPosition(x, y)
                }
            },
        )
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopPipelineAndSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_OVERLAY -> {
                serviceScope.launch {
                    val next = !currentSettings.subtitleEnabled
                    settingsRepository.setSubtitleEnabled(next)
                }
                return START_STICKY
            }
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val dataIntent = IntentCompat.getParcelableExtra(
                    intent,
                    EXTRA_RESULT_DATA,
                    Intent::class.java,
                )
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                    LiveSessionBus.setStatus(
                        ServiceStatus.ERROR,
                        getString(R.string.status_unsupported),
                    )
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (resultCode != Activity.RESULT_OK || dataIntent == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundCompat()
                launchCaptureSession(resultCode, dataIntent)
                return START_STICKY
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun launchCaptureSession(resultCode: Int, dataIntent: Intent) {
        serviceScope.launch {
            currentSettings = settingsRepository.getCurrentSettings()
            if (!currentSettings.hasApiKey) {
                LiveSessionBus.setStatus(ServiceStatus.ERROR, getString(R.string.status_needs_key))
                stopPipelineAndSelf()
                return@launch
            }

            // Watch live settings changes (font size, transparency, voice, toggles)
            settingsJob?.cancel()
            settingsJob = launch {
                settingsRepository.settingsFlow.collectLatest { updated ->
                    currentSettings = updated
                    if (updated.subtitleEnabled && overlayManager.canDrawOverlay()) {
                        if (!overlayManager.isShowing) {
                            overlayManager.show(updated)
                        } else {
                            overlayManager.updateSettings(updated)
                        }
                    } else if (!updated.subtitleEnabled && overlayManager.isShowing) {
                        overlayManager.hide()
                    }
                }
            }

            val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val projection = projectionManager.getMediaProjection(resultCode, dataIntent)
            if (projection == null) {
                LiveSessionBus.setStatus(ServiceStatus.ERROR, getString(R.string.toast_capture_denied))
                stopPipelineAndSelf()
                return@launch
            }
            mediaProjection = projection
            projection.registerCallback(projectionCallback, Handler(Looper.getMainLooper()))

            LiveSessionBus.setRunning(true)
            LiveSessionBus.setDemoOverlayVisible(false)

            if (currentSettings.subtitleEnabled && overlayManager.canDrawOverlay()) {
                overlayManager.show(currentSettings)
            }

            startConcurrentPipeline(projection)
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    @SuppressLint("MissingPermission")
    private fun startConcurrentPipeline(projection: MediaProjection) {
        pipelineJob?.cancel()
        pipelineJob = serviceScope.launch {
            // Consumer 1: Low-latency Gemini Audio -> Simplified Arabic Text
            val translatorJob = launch(Dispatchers.IO) {
                for (wavBytes in translationChannel) {
                    val settings = currentSettings
                    if (!settings.hasApiKey) continue
                    LiveSessionBus.setStatus(ServiceStatus.TRANSLATING)

                    val contextHint = contextLines.joinToString(" | ")
                    when (
                        val result = GeminiApiClient.translateAudioToArabic(
                            apiKey = settings.apiKey,
                            wavBytes = wavBytes,
                            recentContext = contextHint,
                        )
                    ) {
                        is GeminiResult.Success -> {
                            val translated = result.data
                            if (!translated.isNullOrBlank()) {
                                contextLines.addLast(translated)
                                while (contextLines.size > 2) contextLines.removeFirst()

                                // Push text to overlay IMMEDIATELY without waiting for TTS audio
                                LiveSessionBus.appendSubtitleLine(translated)
                                if (settings.subtitleEnabled && overlayManager.isShowing) {
                                    overlayManager.appendTranslatedText(translated)
                                }
                                if (settings.dubbingEnabled) {
                                    dubbingChannel.trySend(translated)
                                }
                            } else {
                                LiveSessionBus.setStatus(ServiceStatus.LISTENING)
                            }
                        }
                        is GeminiResult.Error -> {
                            LiveSessionBus.setStatus(ServiceStatus.ERROR, result.messageAr)
                        }
                    }
                }
            }

            // Consumer 2: Arabic Text -> Natural Dubbing Voice at fixed 1.0x speed (zero audio focus)
            val dubberJob = launch(Dispatchers.IO) {
                for (text in dubbingChannel) {
                    val settings = currentSettings
                    if (!settings.dubbingEnabled || !settings.hasApiKey) continue
                    val voice = settings.selectedVoice
                    LiveSessionBus.setDubbingSpeaking(true)
                    try {
                        val ttsResult = GeminiApiClient.synthesizeArabicSpeech(
                            apiKey = settings.apiKey,
                            text = text,
                            voiceApiName = voice.apiVoiceName,
                        )
                        when (ttsResult) {
                            is GeminiResult.Success -> dubbingPlayer.playPcm(ttsResult.data)
                            is GeminiResult.Error -> {
                                // Keep dubbing uninterrupted using device Arabic voice if available
                                dubbingPlayer.speakFallbackArabic(
                                    text = text,
                                    preferFemale = voice.gender == VoiceGender.FEMALE,
                                )
                            }
                        }
                    } finally {
                        LiveSessionBus.setDubbingSpeaking(false)
                    }
                }
            }

            // Producer: Internal system audio capture via AudioPlaybackCapture (NO microphone)
            val captureJob = launch(Dispatchers.IO) {
                runInternalAudioCaptureLoop(projection)
            }

            captureJob.join()
            translatorJob.cancel()
            dubberJob.cancel()
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    @SuppressLint("MissingPermission")
    private fun runInternalAudioCaptureLoop(projection: MediaProjection) {
        val sampleRate = PcmWavUtil.CAPTURE_SAMPLE_RATE
        val captureConfig = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .build()

        val audioFormat = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()

        val minBuffer = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(sampleRate / 2)

        val record = runCatching {
            AudioRecord.Builder()
                .setAudioFormat(audioFormat)
                .setBufferSizeInBytes(minBuffer * 2)
                .setAudioPlaybackCaptureConfig(captureConfig)
                .build()
        }.getOrNull()

        if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
            LiveSessionBus.setStatus(
                ServiceStatus.ERROR,
                "تعذر بدء التقاط صوت النظام الداخلي.",
            )
            stopPipelineAndSelf()
            return
        }

        audioRecord = record
        record.startRecording()

        // 100ms chunks: 1600 samples * 2 bytes = 3200 bytes
        val frameBytes = ByteArray(3200)
        val preRollBuffer = ArrayDeque<ByteArray>()
        val speechBuffer = ByteArrayOutputStream(sampleRate * 8)

        val rmsThreshold = 310.0
        val minSpeechBytes = (sampleRate * 2 * 550) / 1000 // 0.55s minimum speech
        val maxSpeechBytes = (sampleRate * 2 * 3200) / 1000 // 3.2s low-latency window
        val silenceFlushFrames = 5 // ~500ms trailing silence ends phrase

        var inSpeech = false
        var silentFrameCount = 0

        try {
            while (LiveSessionBus.state.value.isRunning) {
                val read = record.read(frameBytes, 0, frameBytes.size)
                if (read <= 0) continue

                val frameCopy = frameBytes.copyOf(read)
                val rms = PcmWavUtil.computeRms(frameCopy, read)

                if (!inSpeech) {
                    preRollBuffer.addLast(frameCopy)
                    while (preRollBuffer.size > 2) preRollBuffer.removeFirst()

                    if (rms >= rmsThreshold) {
                        inSpeech = true
                        silentFrameCount = 0
                        speechBuffer.reset()
                        preRollBuffer.forEach { speechBuffer.write(it) }
                        preRollBuffer.clear()
                    }
                } else {
                    speechBuffer.write(frameCopy)
                    if (rms < rmsThreshold) {
                        silentFrameCount++
                    } else {
                        silentFrameCount = 0
                    }

                    val shouldFlush = silentFrameCount >= silenceFlushFrames ||
                        speechBuffer.size() >= maxSpeechBytes
                    if (shouldFlush) {
                        val pcm = speechBuffer.toByteArray()
                        speechBuffer.reset()
                        inSpeech = false
                        silentFrameCount = 0

                        if (pcm.size >= minSpeechBytes) {
                            val wav = PcmWavUtil.pcmToWav(pcm, sampleRate)
                            translationChannel.trySend(wav)
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // Clean exit on stop
        } finally {
            runCatching { record.stop() }
            runCatching { record.release() }
            audioRecord = null
        }
    }

    private fun stopPipelineAndSelf() {
        LiveSessionBus.setRunning(false)
        pipelineJob?.cancel()
        pipelineJob = null
        settingsJob?.cancel()
        settingsJob = null
        dubbingPlayer.stopCurrentPlayback()
        overlayManager.hide()

        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null

        runCatching {
            mediaProjection?.unregisterCallback(projectionCallback)
            mediaProjection?.stop()
        }
        mediaProjection = null

        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopPipelineAndSelf()
        dubbingPlayer.release()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notif_channel_desc)
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            101,
            Intent(this, AudioCaptureTranslationService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val toggleBoxIntent = PendingIntent.getService(
            this,
            102,
            Intent(this, AudioCaptureTranslationService::class.java).apply {
                action = ACTION_TOGGLE_OVERLAY
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(R.string.notif_text_listening))
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setSilent(true)
            .addAction(0, getString(R.string.notif_action_toggle_box), toggleBoxIntent)
            .addAction(0, getString(R.string.notif_action_stop), stopIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "sada_arabi_capture_channel"
        private const val NOTIFICATION_ID = 4201
        private const val EXTRA_RESULT_CODE = "extra_result_code"
        private const val EXTRA_RESULT_DATA = "extra_result_data"

        const val ACTION_START = "com.example.action.START_CAPTURE"
        const val ACTION_STOP = "com.example.action.STOP_CAPTURE"
        const val ACTION_TOGGLE_OVERLAY = "com.example.action.TOGGLE_OVERLAY"

        fun createStartIntent(context: Context, resultCode: Int, data: Intent): Intent =
            Intent(context, AudioCaptureTranslationService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }

        fun createStopIntent(context: Context): Intent =
            Intent(context, AudioCaptureTranslationService::class.java).apply {
                action = ACTION_STOP
            }
    }
}
