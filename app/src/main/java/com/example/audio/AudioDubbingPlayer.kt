package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.example.data.PcmAudioChunk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume

/**
 * Plays dubbed Arabic speech at a fixed natural 1.0x speed WITHOUT requesting audio focus,
 * ensuring the original video audio remains at its exact original volume.
 */
class AudioDubbingPlayer(context: Context) {

    private val appContext = context.applicationContext
    private val activeTrack = AtomicReference<AudioTrack?>(null)
    private var fallbackTts: TextToSpeech? = null
    private var ttsReady: Boolean = false

    @Volatile
    private var isStopped: Boolean = false

    private val dubbingAudioAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    /**
     * Streams raw 16-bit signed little-endian mono PCM directly to AudioTrack at native 1.0x speed.
     * Deliberately avoids AudioManager.requestAudioFocus so original media never ducks or pauses.
     */
    suspend fun playPcm(chunk: PcmAudioChunk) = withContext(Dispatchers.IO) {
        if (chunk.pcmBytes.isEmpty()) return@withContext
        isStopped = false

        val minBuf = AudioTrack.getMinBufferSize(
            chunk.sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(4096)

        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(chunk.sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()

        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(dubbingAudioAttributes)
                .setAudioFormat(format)
                .setBufferSizeInBytes(minBuf.coerceAtLeast(chunk.pcmBytes.size.coerceAtMost(minBuf * 4)))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.getOrNull() ?: return@withContext

        activeTrack.getAndSet(track)?.let { old ->
            runCatching { old.stop() }
            runCatching { old.release() }
        }

        try {
            // Fixed natural 1.0x speed & full clear dubbing volume without touching original media volume
            track.setVolume(1.0f)
            track.play()

            var offset = 0
            val writeChunk = 4096
            while (offset < chunk.pcmBytes.size && !isStopped) {
                val count = (chunk.pcmBytes.size - offset).coerceAtMost(writeChunk)
                val written = track.write(chunk.pcmBytes, offset, count)
                if (written <= 0) break
                offset += written
            }
            if (!isStopped) {
                // Allow tail samples to drain naturally
                val frameBytes = 2
                val totalMs = ((chunk.pcmBytes.size / frameBytes) * 1000L) / chunk.sampleRate
                val drainWait = (totalMs.coerceAtMost(240L)).coerceAtLeast(60L)
                Thread.sleep(drainWait)
            }
        } catch (_: InterruptedException) {
            // Cancelled cleanly
        } catch (_: Exception) {
            // Track interrupted or released
        } finally {
            activeTrack.compareAndSet(track, null)
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }

    /**
     * Graceful on-device Arabic TTS fallback at fixed 1.0x natural speed if Gemini TTS is unavailable.
     */
    suspend fun speakFallbackArabic(text: String, preferFemale: Boolean): Boolean =
        withContext(Dispatchers.Main) {
            if (text.isBlank()) return@withContext false
            val engine = ensureTtsInitialized() ?: return@withContext false

            val arLocale = Locale.forLanguageTag("ar")
            engine.language = arLocale
            engine.setSpeechRate(1.0f)
            engine.setPitch(1.0f)
            engine.setAudioAttributes(dubbingAudioAttributes)

            runCatching {
                val arVoices = engine.voices?.filter { it.locale.language == "ar" }.orEmpty()
                val chosen = if (preferFemale) {
                    arVoices.firstOrNull {
                        it.name.contains("female", true) ||
                            it.name.contains("ard", true) ||
                            it.name.contains("wavenet-a", true)
                    } ?: arVoices.firstOrNull()
                } else {
                    arVoices.firstOrNull {
                        it.name.contains("male", true) ||
                            it.name.contains("wavenet-b", true) ||
                            it.name.contains("wavenet-c", true)
                    } ?: arVoices.firstOrNull()
                }
                if (chosen != null) engine.voice = chosen
            }

            suspendCancellableCoroutine { cont ->
                val utteranceId = UUID.randomUUID().toString()
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) = Unit
                    override fun onDone(id: String?) {
                        if (id == utteranceId && cont.isActive) cont.resume(true)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(id: String?) {
                        if (id == utteranceId && cont.isActive) cont.resume(false)
                    }
                })
                val params = Bundle()
                val queued = engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
                if (queued != TextToSpeech.SUCCESS && cont.isActive) {
                    cont.resume(false)
                }
                cont.invokeOnCancellation {
                    runCatching { engine.stop() }
                }
            }
        }

    private suspend fun ensureTtsInitialized(): TextToSpeech? {
        if (ttsReady && fallbackTts != null) return fallbackTts
        return suspendCancellableCoroutine { cont ->
            var instance: TextToSpeech? = null
            instance = TextToSpeech(appContext) { status ->
                ttsReady = status == TextToSpeech.SUCCESS
                if (ttsReady) {
                    fallbackTts = instance
                    if (cont.isActive) cont.resume(instance)
                } else {
                    if (cont.isActive) cont.resume(null)
                }
            }
            cont.invokeOnCancellation {
                if (!ttsReady) runCatching { instance?.shutdown() }
            }
        }
    }

    fun stopCurrentPlayback() {
        isStopped = true
        activeTrack.getAndSet(null)?.let { track ->
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.stop() }
            runCatching { track.release() }
        }
        runCatching { fallbackTts?.stop() }
    }

    fun release() {
        stopCurrentPlayback()
        runCatching { fallbackTts?.shutdown() }
        fallbackTts = null
        ttsReady = false
    }
}
