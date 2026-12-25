package com.example

import com.example.data.GeminiApiClient
import com.example.data.PcmWavUtil
import com.example.model.VoiceCatalog
import com.example.model.VoiceGender
import com.example.overlay.SubtitleLineBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SadaArabiUnitTest {

    @Test
    fun defaultVoiceIsClearFemale() {
        val defaultVoice = VoiceCatalog.defaultVoice
        assertEquals(VoiceGender.FEMALE, defaultVoice.gender)
        assertTrue(defaultVoice.isDefault)
        assertEquals("aoede", defaultVoice.id)
    }

    @Test
    fun lineBufferAccumulatesHorizontallyAndTrimsOldestWordsWhenOverTwoLines() {
        val buffer = SubtitleLineBuffer(staleResetMillis = 10_000L, maxStoredWords = 40)
        buffer.appendPhrase("مرحبا بكم اليوم", nowMillis = 1_000L)
        buffer.appendPhrase("في تجربة الترجمة", nowMillis = 2_000L)

        // Simulate a narrow width where each line fits ~3 words (so 2 lines fit max 6 words)
        val fitted = buffer.fitToTwoLines(maxLines = 2) { candidate ->
            val wordCount = candidate.split(" ").size
            (wordCount + 2) / 3
        }
        assertEquals(6, fitted.split(" ").size)

        buffer.appendPhrase("العربية الفورية الآن", nowMillis = 3_000L)
        val shifted = buffer.fitToTwoLines(maxLines = 2) { candidate ->
            val wordCount = candidate.split(" ").size
            (wordCount + 2) / 3
        }
        assertTrue(shifted.endsWith("العربية الفورية الآن"))
        assertTrue(shifted.split(" ").size <= 6)
    }

    @Test
    fun lineBufferResetsAfterLongSilence() {
        val buffer = SubtitleLineBuffer(staleResetMillis = 5_000L)
        buffer.appendPhrase("جملة قديمة جداً", nowMillis = 1_000L)
        buffer.appendPhrase("جملة جديدة", nowMillis = 8_000L)
        assertEquals("جملة جديدة", buffer.currentText())
    }

    @Test
    fun wavEncoderProducesValidRiffHeader() {
        val pcm = ByteArray(3200) { 0x10 }
        val wav = PcmWavUtil.pcmToWav(pcm, sampleRate = 16_000)
        assertEquals(pcm.size + 44, wav.size)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        assertEquals("data", String(wav, 36, 4, Charsets.US_ASCII))
    }

    @Test
    fun rmsCalculatorReturnsZeroForSilenceAndPositiveForTone() {
        val silence = ByteArray(640)
        assertEquals(0.0, PcmWavUtil.computeRms(silence, silence.size), 0.001)

        val tone = ByteArray(640)
        for (i in tone.indices step 2) {
            // Little-endian +1000
            tone[i] = (1000 and 0xFF).toByte()
            tone[i + 1] = ((1000 ushr 8) and 0xFF).toByte()
        }
        assertEquals(1000.0, PcmWavUtil.computeRms(tone, tone.size), 0.5)
    }

    @Test
    fun cleanSubtitleTextStripsQuotesAndExtraWhitespace() {
        val raw = "«مرحباً\n  بكم في \"صدى عربي\"»"
        assertEquals("مرحباً بكم في صدى عربي", GeminiApiClient.cleanSubtitleText(raw))
    }

    @Test
    fun selectBestModelsPrefersLatestGeminiModelsOverLegacy25() {
        val available = listOf(
            "gemini-2.5-flash",
            "gemini-3.5-flash-lite",
            "gemini-3.8-flash",
            "gemini-4-hydrogen",
            "gemini-2.5-flash-preview-tts",
            "gemini-3.8-flash-tts",
            "gemini-text-embedding-004",
        )
        val resolved = GeminiApiClient.selectBestModels(available)
        assertEquals("gemini-4-hydrogen", resolved?.translationModel)
        assertEquals("gemini-3.8-flash-tts", resolved?.ttsModel)
    }

    @Test
    fun selectBestModelsFallsBackGracefullyToUnknownFutureGeminiVersion() {
        val available = listOf(
            "gemini-4.2-flash",
            "gemini-4.2-flash-tts",
            "gemini-imagen-5",
        )
        val resolved = GeminiApiClient.selectBestModels(available)
        assertEquals("gemini-4.2-flash", resolved?.translationModel)
        assertEquals("gemini-4.2-flash-tts", resolved?.ttsModel)
    }

    @Test
    fun normalizeToPcmChunkStripsRiffWavHeader() {
        val pcm = ByteArray(100) { 0x22 }
        val wav = PcmWavUtil.pcmToWav(pcm, sampleRate = 24_000)
        val normalized = GeminiApiClient.normalizeToPcmChunk(wav, "audio/wav")
        assertEquals(24_000, normalized.sampleRate)
        assertEquals(100, normalized.pcmBytes.size)
        assertEquals(0x22.toByte(), normalized.pcmBytes[0])
    }
}
