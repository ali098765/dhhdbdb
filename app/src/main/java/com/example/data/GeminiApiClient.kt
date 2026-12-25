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

/**
 * Direct low-latency Gemini REST client using the user's locally stored API key.
 * No Firebase, no login, no token tracking.
 */
object GeminiApiClient {
    private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
    private const val TRANSLATION_MODEL = "gemini-2.5-flash"
    private const val TTS_MODEL = "gemini-2.5-flash-preview-tts"
    private const val SILENCE_TOKEN = "[SILENCE]"
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(4, 2, TimeUnit.MINUTES))
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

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

    suspend fun testConnection(apiKey: String): GeminiResult<Unit> = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.isEmpty()) {
            return@withContext GeminiResult.Error("الرجاء إدخال مفتاح API أولاً.")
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
                    .put("maxOutputTokens", 8)
                    .put("temperature", 0.0)
                    .put("thinkingConfig", JSONObject().put("thinkingBudget", 0)),
            )
        }

        val request = Request.Builder()
            .url("$BASE_URL/$TRANSLATION_MODEL:generateContent")
            .addHeader("x-goog-api-key", key)
            .post(bodyJson.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        executeSafely(request) { _ -> GeminiResult.Success(Unit) }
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
                    .put("maxOutputTokens", 180)
                    .put("thinkingConfig", JSONObject().put("thinkingBudget", 0)),
            )
        }

        val request = Request.Builder()
            .url("$BASE_URL/$TRANSLATION_MODEL:generateContent")
            .addHeader("x-goog-api-key", key)
            .post(bodyJson.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        executeSafely(request) { responseStr ->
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

        val request = Request.Builder()
            .url("$BASE_URL/$TTS_MODEL:generateContent")
            .addHeader("x-goog-api-key", key)
            .post(bodyJson.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        executeSafely(request) { responseStr ->
            val chunk = extractInlineAudio(responseStr)
                ?: return@executeSafely GeminiResult.Error("لم يتم استلام صوت من الخادم.")
            if (cacheKey != null) {
                previewCache[cacheKey] = chunk
            }
            GeminiResult.Success(chunk)
        }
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
        } catch (e: Exception) {
            GeminiResult.Error("تعذر الاتصال بالإنترنت أو خادم الترجمة.")
        }
    }

    private fun mapHttpError(code: Int, rawBody: String): String {
        return when (code) {
            400 -> if (rawBody.contains("API_KEY", ignoreCase = true)) {
                "مفتاح API غير صالح. تأكد من نسخه بشكل صحيح."
            } else {
                "طلب غير مقبول من الخادم. تحقق من إعدادات المفتاح."
            }
            401, 403 -> "مفتاح API غير مصرح به أو غير مفعل."
            429 -> "تم الوصول للحد المؤقت للطلبات، حاول بعد لحظات."
            404 -> "النموذج الصوتي غير متاح حالياً لهذا المفتاح."
            else -> "تعذر إتمام الطلب (رمز $code)."
        }
    }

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
                val pcmBytes = Base64.decode(dataB64, Base64.DEFAULT)
                val sampleRate = parseSampleRate(mimeType)
                return PcmAudioChunk(pcmBytes = pcmBytes, sampleRate = sampleRate)
            }
        }
        null
    }.getOrNull()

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
