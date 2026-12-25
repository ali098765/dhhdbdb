package com.example.data

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class PcmAudioChunk(
    val pcmBytes: ByteArray,
    val sampleRate: Int = 24_000,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PcmAudioChunk) return false
        return sampleRate == other.sampleRate && pcmBytes.contentEquals(other.pcmBytes)
    }

    override fun hashCode(): Int = 31 * pcmBytes.contentHashCode() + sampleRate
}

sealed class GeminiResult<out T> {
    data class Success<T>(val data: T) : GeminiResult<T>()
    data class Error(val messageAr: String, val httpCode: Int? = null) : GeminiResult<Nothing>()
}

data class ResolvedModels(
    val translationModel: String,
    val ttsModel: String?,
)

/**
 * Direct low-latency Gemini REST client using the user's locally stored API key.
 * Automatically discovers the newest compatible Gemini 4 / 3.8 / 3.5 models enabled for the key
 * via `/v1beta/models`, eliminating 404 errors caused by retired legacy model IDs.
 * No Firebase, no login, no token tracking.
 */
object GeminiApiClient {
    private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
    private const val SILENCE_TOKEN = "[SILENCE]"
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    // Ordered newest-first fallback lists (updated for 2026 Gemini 4 / 3.8 / 3.5 ecosystem)
    internal val PREFERRED_TRANSLATION_MODELS = listOf(
        "gemini-4-hydrogen",
        "gemini-4-flash",
        "gemini-4-neon",
        "gemini-3.8-flash",
        "gemini-3.8-flash-lite",
        "gemini-3.5-flash-lite",
        "gemini-3.5-flash",
        "gemini-3.1-flash-lite",
        "gemini-3.1-flash",
        "gemini-3-flash-preview",
        "gemini-flash-latest",
        "gemini-flash-lite-latest",
        "gemini-2.5-flash",
    )

    internal val PREFERRED_TTS_MODELS = listOf(
        "gemini-4-flash-tts",
        "gemini-3.8-flash-lite-tts",
        "gemini-3.8-flash-tts",
        "gemini-3.5-flash-tts",
        "gemini-3.1-flash-tts",
        "gemini-3.1-flash-tts-preview",
        "gemini-2.5-flash-preview-tts",
    )

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(4, 2, TimeUnit.MINUTES))
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    // Keyed by hashCode of trimmed API key so switching keys re-discovers cleanly
    private val resolvedModelsCache = ConcurrentHashMap<Int, ResolvedModels>()

    // In-memory cache for voice sample previews so repeated taps replay instantly
    private val previewCache = ConcurrentHashMap<String, PcmAudioChunk>()

    private val systemPromptNetflixArabic = """
        أنت مترجم أفلام ومسلسلات محترف بأسلوب نتفليكس العربي.
        استمع إلى المقطع الصوتي وترجم الكلام المنطوق مباشرة إلى اللغة العربية الفصحى المبسطة والواضحة والطبيعية.
        القواعد الصارمة:
        1. أعد الترجمة العربية فقط دون أي مقدمات أو شرح أو علامات اقتباس أو توقيت.
        2. اجعل الصياغة قصيرة وطبيعية ومفهومة فوراً كما في ترجمات نتفليكس الاحترافية.
        3. إذا كان الصوت بالفعل باللغة العربية، اكتب الكلام كما يُقال بفصحى مبسطة نظيفة.
        4. إذا لم يوجد كلام بشري مفهوم (صمت، موسيقى فقط، مؤثرات صوتية، ضوضاء)، أعد الكلمة التالية فقط: $SILENCE_TOKEN
    """.trimIndent()

    fun clearModelCache() {
        resolvedModelsCache.clear()
    }

    /**
     * Queries `/v1beta/models` for the user's API key and selects the newest compatible
     * translation and TTS models available right now.
     */
    private fun discoverModels(apiKey: String, forceRefresh: Boolean = false): GeminiResult<ResolvedModels> {
        val cacheKey = apiKey.hashCode()
        if (!forceRefresh) {
            resolvedModelsCache[cacheKey]?.let { return GeminiResult.Success(it) }
        }

        val request = Request.Builder()
            .url("$BASE_URL?pageSize=200")
            .addHeader("x-goog-api-key", apiKey)
            .get()
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return GeminiResult.Error(mapHttpError(response.code, rawBody), response.code)
                }
                val modelNames = parseGenerateContentModels(rawBody)
                val resolved = selectBestModels(modelNames)
                if (resolved != null) {
                    resolvedModelsCache[cacheKey] = resolved
                    GeminiResult.Success(resolved)
                } else {
                    GeminiResult.Error("لم يتم العثور على نموذج ترجمة متاح لهذا المفتاح.", 404)
                }
            }
        } catch (_: Exception) {
            GeminiResult.Error("تعذر الاتصال بالإنترنت أو خادم Gemini.")
        }
    }

    internal fun parseGenerateContentModels(jsonStr: String): List<String> = runCatching {
        val root = JSONObject(jsonStr)
        val modelsArray = root.optJSONArray("models") ?: return emptyList()
        val available = mutableListOf<String>()
        for (i in 0 until modelsArray.length()) {
            val obj = modelsArray.getJSONObject(i)
            val fullName = obj.optString("name", "")
            val id = fullName.removePrefix("models/").trim()
            if (id.isEmpty()) continue

            val methods = obj.optJSONArray("supportedGenerationMethods")
            var supportsGenerate = false
            if (methods != null) {
                for (j in 0 until methods.length()) {
                    if (methods.optString(j) == "generateContent") {
                        supportsGenerate = true
                        break
                    }
                }
            }
            if (supportsGenerate) {
                available.add(id)
            }
        }
        available
    }.getOrDefault(emptyList())

    internal fun selectBestModels(availableIds: List<String>): ResolvedModels? {
        if (availableIds.isEmpty()) return null
        val availableSet = availableIds.toSet()

        val excludedKeywords = listOf(
            "embedding", "embed", "imagen", "veo", "lyria",
            "aqa", "robotics", "computer-use", "banana", "image",
            "tts", "transcribe", "bisect", "whisper", "audio-generation",
        )

        val preferredTranslation = PREFERRED_TRANSLATION_MODELS.firstOrNull { it in availableSet }
            ?: availableIds
                .filter { id ->
                    val lower = id.lowercase()
                    lower.startsWith("gemini-") && excludedKeywords.none { lower.contains(it) }
                }
                .sortedWith(
                    compareByDescending<String> { extractMajorMinorScore(it) }
                        .thenByDescending { it.contains("flash-lite", ignoreCase = true) }
                        .thenByDescending { it.contains("flash", ignoreCase = true) }
                        .thenByDescending { !it.contains("preview", ignoreCase = true) && !it.contains("exp", ignoreCase = true) },
                )
                .firstOrNull()
            ?: return null

        val preferredTts = PREFERRED_TTS_MODELS.firstOrNull { it in availableSet }
            ?: availableIds
                .filter { id ->
                    val lower = id.lowercase()
                    lower.startsWith("gemini-") && lower.contains("tts")
                }
                .sortedWith(
                    compareByDescending<String> { extractMajorMinorScore(it) }
                        .thenByDescending { it.contains("flash-lite", ignoreCase = true) }
                        .thenByDescending { it.contains("flash", ignoreCase = true) }
                        .thenByDescending { !it.contains("preview", ignoreCase = true) },
                )
                .firstOrNull()

        return ResolvedModels(
            translationModel = preferredTranslation,
            ttsModel = preferredTts,
        )
    }

    private fun extractMajorMinorScore(modelId: String): Int {
        val match = Regex("""gemini-(\d+)(?:\.(\d+))?""", RegexOption.IGNORE_CASE).find(modelId)
            ?: return 0
        val major = match.groupValues.getOrNull(1)?.toIntOrNull() ?: 0
        val minor = match.groupValues.getOrNull(2)?.toIntOrNull() ?: 0
        return major * 100 + minor
    }

    suspend fun testConnection(apiKey: String): GeminiResult<ResolvedModels> = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.isEmpty()) {
            return@withContext GeminiResult.Error("الرجاء إدخال مفتاح API أولاً.")
        }

        // Always refresh model list on explicit connection test so user gets latest available Gemini model
        val discovered = when (val res = discoverModels(key, forceRefresh = true)) {
            is GeminiResult.Success -> res.data
            is GeminiResult.Error -> return@withContext res
        }

        val bodyJson = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", "أجب بكلمة واحدة فقط: جاهز")),
                    ),
                ),
            )
            put(
                "generationConfig",
                JSONObject()
                    .put("maxOutputTokens", 12)
                    .put("temperature", 0.0),
            )
        }

        val candidates = buildList {
            add(discovered.translationModel)
            PREFERRED_TRANSLATION_MODELS.forEach { if (it !in this) add(it) }
        }.take(4)

        var lastError: GeminiResult.Error? = null
        for (modelId in candidates) {
            val request = Request.Builder()
                .url("$BASE_URL/$modelId:generateContent")
                .addHeader("x-goog-api-key", key)
                .post(bodyJson.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()

            when (val res = executeSafely(request) { _ -> GeminiResult.Success(Unit) }) {
                is GeminiResult.Success -> {
                    val updated = discovered.copy(translationModel = modelId)
                    resolvedModelsCache[key.hashCode()] = updated
                    return@withContext GeminiResult.Success(updated)
                }
                is GeminiResult.Error -> {
                    lastError = res
                    if (res.httpCode != 404 && res.httpCode != 400) {
                        return@withContext res
                    }
                }
            }
        }
        lastError ?: GeminiResult.Error("تعذر العثور على نموذج متاح لهذا المفتاح.")
    }

    suspend fun translateAudioToArabic(
        apiKey: String,
        wavBytes: ByteArray,
        recentContext: String,
    ): GeminiResult<String?> = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.isEmpty()) {
            return@withContext GeminiResult.Error("مفتاح Gemini API غير موجود.")
        }

        val resolved = when (val res = discoverModels(key)) {
            is GeminiResult.Success -> res.data
            is GeminiResult.Error -> return@withContext res
        }

        val base64Audio = Base64.encodeToString(wavBytes, Base64.NO_WRAP)
        val userPrompt = buildString {
            append("ترجم الكلام المنطوق في هذا المقطع الصوتي إلى فصحى مبسطة واضحة.")
            if (recentContext.isNotBlank()) {
                append("\nالسياق السابق (للاتساق فقط، لا تعد ترجمته): ")
                append(recentContext)
            }
        }

        val parts = JSONArray()
            .put(JSONObject().put("text", userPrompt))
            .put(
                JSONObject().put(
                    "inline_data",
                    JSONObject()
                        .put("mime_type", "audio/wav")
                        .put("data", base64Audio),
                ),
            )

        val bodyJson = JSONObject().apply {
            put(
                "system_instruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", systemPromptNetflixArabic)),
                ),
            )
            put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.2)
                    .put("maxOutputTokens", 220),
            )
        }

        val firstAttempt = callTranslateModel(key, resolved.translationModel, bodyJson)
        if (firstAttempt is GeminiResult.Error && firstAttempt.httpCode == 404) {
            // Re-discover once in case Google rotated model IDs mid-session
            val refreshed = discoverModels(key, forceRefresh = true)
            if (refreshed is GeminiResult.Success) {
                return@withContext callTranslateModel(key, refreshed.data.translationModel, bodyJson)
            }
        }
        firstAttempt
    }

    private fun callTranslateModel(
        apiKey: String,
        modelId: String,
        bodyJson: JSONObject,
    ): GeminiResult<String?> {
        val request = Request.Builder()
            .url("$BASE_URL/$modelId:generateContent")
            .addHeader("x-goog-api-key", apiKey)
            .post(bodyJson.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return executeSafely(request) { responseStr ->
            val text = extractFirstText(responseStr)?.trim().orEmpty()
            val cleaned = cleanSubtitleText(text)
            if (cleaned.isEmpty() || cleaned.contains(SILENCE_TOKEN, ignoreCase = true)) {
                GeminiResult.Success(null)
            } else {
                GeminiResult.Success(cleaned)
            }
        }
    }

    suspend fun synthesizeArabicSpeech(
        apiKey: String,
        text: String,
        voiceApiName: String,
        cacheKey: String? = null,
    ): GeminiResult<PcmAudioChunk> = withContext(Dispatchers.IO) {
        if (cacheKey != null) {
            previewCache[cacheKey]?.let { return@withContext GeminiResult.Success(it) }
        }

        val key = apiKey.trim()
        if (key.isEmpty()) {
            return@withContext GeminiResult.Error("مفتاح Gemini API غير موجود.")
        }

        val discovered = when (val res = discoverModels(key)) {
            is GeminiResult.Success -> res.data
            is GeminiResult.Error -> return@withContext res
        }

        val ttsCandidates = buildList {
            discovered.ttsModel?.let { add(it) }
            PREFERRED_TTS_MODELS.forEach { if (it !in this) add(it) }
        }.take(4)

        val speechPrompt = "اقرأ النص العربي التالي بصوت طبيعي وواضح وبسرعة ثابتة ومريحة دون إضافة أي كلام: $text"
        val bodyJson = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", speechPrompt)),
                    ),
                ),
            )
            put(
                "generationConfig",
                JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put(
                        "speechConfig",
                        JSONObject().put(
                            "voiceConfig",
                            JSONObject().put(
                                "prebuiltVoiceConfig",
                                JSONObject().put("voiceName", voiceApiName),
                            ),
                        ),
                    ),
            )
        }

        var lastError: GeminiResult.Error? = null
        for (modelId in ttsCandidates) {
            val request = Request.Builder()
                .url("$BASE_URL/$modelId:generateContent")
                .addHeader("x-goog-api-key", key)
                .post(bodyJson.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()

            when (
                val res = executeSafely(request) { responseStr ->
                    val chunk = extractInlineAudio(responseStr)
                        ?: return@executeSafely GeminiResult.Error("لم يتم استلام صوت من الخادم.")
                    GeminiResult.Success(chunk)
                }
            ) {
                is GeminiResult.Success -> {
                    resolvedModelsCache[key.hashCode()] = discovered.copy(ttsModel = modelId)
                    if (cacheKey != null) previewCache[cacheKey] = res.data
                    return@withContext res
                }
                is GeminiResult.Error -> {
                    lastError = res
                    if (res.httpCode != 404 && res.httpCode != 400) {
                        return@withContext res
                    }
                }
            }
        }

        lastError ?: GeminiResult.Error("النموذج الصوتي غير متاح حالياً لهذا المفتاح.", 404)
    }

    private inline fun <T> executeSafely(
        request: Request,
        crossinline parser: (String) -> GeminiResult<T>,
    ): GeminiResult<T> {
        return try {
            httpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val userError = mapHttpError(response.code, rawBody)
                    return GeminiResult.Error(userError, response.code)
                }
                parser(rawBody)
            }
        } catch (_: Exception) {
            GeminiResult.Error("تعذر الاتصال بالإنترنت أو خادم الترجمة.")
        }
    }

    private fun mapHttpError(code: Int, rawBody: String): String {
        val apiMessage = extractApiErrorMessage(rawBody)
        return when (code) {
            400 -> when {
                rawBody.contains("API_KEY", ignoreCase = true) ->
                    "مفتاح API غير صالح. تأكد من نسخه بشكل صحيح."
                apiMessage != null -> "طلب غير مقبول: $apiMessage"
                else -> "طلب غير مقبول من الخادم. تحقق من إعدادات المفتاح."
            }
            401, 403 -> "مفتاح API غير مصرح به أو غير مفعل."
            429 -> "تم الوصول للحد المؤقت للطلبات، حاول بعد لحظات."
            404 -> if (apiMessage != null) {
                "النموذج غير متاح حالياً ($apiMessage)."
            } else {
                "النموذج غير متاح حالياً لهذا المفتاح."
            }
            else -> "تعذر إتمام الطلب (رمز $code)."
        }
    }

    private fun extractApiErrorMessage(rawBody: String): String? = runCatching {
        val root = JSONObject(rawBody)
        val msg = root.optJSONObject("error")?.optString("message", "").orEmpty().trim()
        if (msg.isNotEmpty()) msg.take(120) else null
    }.getOrNull()

    private fun extractFirstText(jsonStr: String): String? = runCatching {
        val root = JSONObject(jsonStr)
        val candidates = root.optJSONArray("candidates") ?: return null
        if (candidates.length() == 0) return null
        val content = candidates.getJSONObject(0).optJSONObject("content") ?: return null
        val parts = content.optJSONArray("parts") ?: return null
        for (i in 0 until parts.length()) {
            val part = parts.getJSONObject(i)
            val txt = part.optString("text", "")
            if (txt.isNotBlank()) return txt
        }
        null
    }.getOrNull()

    private fun extractInlineAudio(jsonStr: String): PcmAudioChunk? = runCatching {
        val root = JSONObject(jsonStr)
        val candidates = root.optJSONArray("candidates") ?: return null
        if (candidates.length() == 0) return null
        val content = candidates.getJSONObject(0).optJSONObject("content") ?: return null
        val parts = content.optJSONArray("parts") ?: return null
        for (i in 0 until parts.length()) {
            val part = parts.getJSONObject(i)
            val inlineData = part.optJSONObject("inlineData")
                ?: part.optJSONObject("inline_data")
                ?: continue
            val dataB64 = inlineData.optString("data", "")
            val mimeType = inlineData.optString("mimeType", inlineData.optString("mime_type", ""))
            if (dataB64.isNotEmpty()) {
                val rawBytes = Base64.decode(dataB64, Base64.DEFAULT)
                return normalizeToPcmChunk(rawBytes, mimeType)
            }
        }
        null
    }.getOrNull()

    /**
     * Handles both raw 16-bit PCM (`audio/L16;rate=24000`) and WAV containers (`RIFF...WAVE`).
     */
    internal fun normalizeToPcmChunk(rawBytes: ByteArray, mimeType: String): PcmAudioChunk {
        val isWavHeader = rawBytes.size > 44 &&
            rawBytes[0] == 'R'.code.toByte() &&
            rawBytes[1] == 'I'.code.toByte() &&
            rawBytes[2] == 'F'.code.toByte() &&
            rawBytes[3] == 'F'.code.toByte()

        if (isWavHeader) {
            val sampleRate = readIntLe(rawBytes, 24).takeIf { it in 8_000..96_000 } ?: 24_000
            val pcmPayload = rawBytes.copyOfRange(44, rawBytes.size)
            return PcmAudioChunk(pcmBytes = pcmPayload, sampleRate = sampleRate)
        }
        return PcmAudioChunk(
            pcmBytes = rawBytes,
            sampleRate = parseSampleRate(mimeType),
        )
    }

    private fun readIntLe(bytes: ByteArray, offset: Int): Int {
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
    }

    private fun parseSampleRate(mimeType: String): Int {
        val regex = Regex("""rate=(\d+)""", RegexOption.IGNORE_CASE)
        val match = regex.find(mimeType)?.groupValues?.getOrNull(1)?.toIntOrNull()
        return match ?: 24_000
    }

    internal fun cleanSubtitleText(raw: String): String {
        return raw
            .replace("\"", "")
            .replace("«", "")
            .replace("»", "")
            .replace("\n", " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }
}
