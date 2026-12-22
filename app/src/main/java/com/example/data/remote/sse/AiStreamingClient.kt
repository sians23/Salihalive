package com.example.data.remote.sse

import com.example.core.common.AppError
import com.example.di.IoDispatcher
import com.example.domain.model.ApiFormat
import com.example.domain.model.ChatMessage
import com.example.domain.model.ConnectionTestResult
import com.example.domain.model.MessageRole
import com.example.domain.model.ServerConfig
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Token bazlı streaming olayları.
 */
sealed interface StreamEvent {
    data class Token(val text: String) : StreamEvent
    data object Completed : StreamEvent
    data class Failure(val error: AppError) : StreamEvent
}

/**
 * OpenAI uyumlu SSE (/v1/chat/completions), Ollama NDJSON (/api/chat) ve özel
 * ücretsiz/kendi barındırılan sunucularla canlı token akışı ve bağlantı testi sağlar.
 */
@Singleton
class AiStreamingClient @Inject constructor(
    private val okHttpClient: OkHttpClient,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    /**
     * Sohbet geçmişini sunucuya gönderir ve gelen token'ları Flow olarak yayar.
     * Coroutine iptal edildiğinde HTTP bağlantısı hemen sonlandırılır.
     */
    fun streamChat(
        config: ServerConfig,
        history: List<ChatMessage>
    ): Flow<StreamEvent> = flow {
        val url = config.resolvedChatUrl()
        if (url.isBlank()) {
            emit(StreamEvent.Failure(AppError.InvalidConfiguration("Sunucu adresi boş.")))
            return@flow
        }

        val payload = buildChatRequestBody(config, history)
        val requestBuilder = Request.Builder()
            .url(url)
            .header("Accept", "text/event-stream, application/x-ndjson, application/json")
            .post(payload.toString().toRequestBody(jsonMediaType))

        val call = try {
            okHttpClient.newCall(requestBuilder.build())
        } catch (e: IllegalArgumentException) {
            emit(StreamEvent.Failure(AppError.InvalidConfiguration(e.message ?: "Geçersiz URL")))
            return@flow
        }

        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    val errorDetail = runCatching { response.body?.string()?.take(220) }.getOrNull()
                    android.util.Log.e("AiStreamingClient", "HTTP ${response.code} for ${config.modelName}: ${errorDetail.orEmpty()}")
                    emit(StreamEvent.Failure(classifyHttpError(response.code, errorDetail)))
                    return@flow
                }

                val body = response.body ?: run {
                    emit(StreamEvent.Failure(AppError.Unknown("Sunucudan boş yanıt döndü.")))
                    return@flow
                }

                val source = body.source()
                var emittedAny = false

                while (!source.exhausted() && currentCoroutineContext().isActive) {
                    val line = source.readUtf8Line() ?: break
                    val trimmed = line.trim()
                    if (trimmed.isEmpty() || trimmed.startsWith(":")) continue

                    when (config.apiFormat) {
                        ApiFormat.OPENAI_COMPATIBLE -> {
                            val dataPayload = if (trimmed.startsWith("data:")) {
                                trimmed.removePrefix("data:").trim()
                            } else {
                                // Bazı uyumlu sunucular stream=false gibi tek JSON döndürebilir
                                trimmed
                            }
                            if (dataPayload == "[DONE]") break
                            val token = extractOpenAiToken(dataPayload)
                            if (!token.isNullOrEmpty()) {
                                emittedAny = true
                                emit(StreamEvent.Token(token))
                            }
                        }

                        ApiFormat.OLLAMA -> {
                            val (token, done) = extractOllamaToken(trimmed)
                            if (!token.isNullOrEmpty()) {
                                emittedAny = true
                                emit(StreamEvent.Token(token))
                            }
                            if (done) break
                        }

                        ApiFormat.CUSTOM -> {
                            val dataPayload = trimmed.removePrefix("data:").trim()
                            if (dataPayload == "[DONE]") break
                            val token = extractOpenAiToken(dataPayload)
                                ?: extractOllamaToken(dataPayload).first
                                ?: extractGenericToken(dataPayload)
                            if (!token.isNullOrEmpty()) {
                                emittedAny = true
                                emit(StreamEvent.Token(token))
                            }
                        }
                    }
                }

                if (!emittedAny && currentCoroutineContext().isActive) {
                    emit(StreamEvent.Failure(AppError.Unknown("Sunucudan okunabilir bir yanıt gelmedi.")))
                } else {
                    emit(StreamEvent.Completed)
                }
            }
        } catch (e: Exception) {
            if (!currentCoroutineContext().isActive || call.isCanceled()) {
                return@flow
            }
            emit(StreamEvent.Failure(classifyException(e)))
        } finally {
            if (!call.isCanceled() && !currentCoroutineContext().isActive) {
                call.cancel()
            }
        }
    }.flowOn(ioDispatcher)

    /**
     * Sunucuya ping atıp yanıt süresini (ms) ve mevcut model listesini döndürür.
     */
    suspend fun testConnection(config: ServerConfig): ConnectionTestResult = withContext(ioDispatcher) {
        val url = config.resolvedPingUrl()
        if (url.isBlank()) {
            return@withContext ConnectionTestResult(
                success = false,
                message = "Sunucu adresi girilmedi."
            )
        }

        val pingClient = okHttpClient.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()

        val requestBuilder = Request.Builder().url(url).get()
        val start = System.currentTimeMillis()
        try {
            val request = requestBuilder.build()
            pingClient.newCall(request).execute().use { response ->
                val elapsed = System.currentTimeMillis() - start
                val rawBody = runCatching { response.body?.string().orEmpty() }.getOrDefault("")

                if (response.isSuccessful) {
                    val models = extractModels(rawBody, config.apiFormat)
                    ConnectionTestResult(
                        success = true,
                        latencyMs = elapsed,
                        statusCode = response.code,
                        message = "Bağlantı başarılı (${elapsed} ms)",
                        detectedModels = models
                    )
                } else {
                    val msg = when (response.code) {
                        401, 403 -> "Yetkilendirme hatası (${response.code}). API anahtarını kontrol edin."
                        404 -> "Sunucu erişilebilir (${elapsed} ms) ancak model listesi bulunamadı (404)."
                        429 -> "İstek sınırı aşıldı (429)."
                        in 500..599 -> "Sunucu hatası (${response.code})."
                        else -> "HTTP hatası (${response.code})."
                    }
                    ConnectionTestResult(
                        success = response.code == 404, // Bazı özel sunucularda /models yoktur ama sunucu ayaktadır
                        latencyMs = elapsed,
                        statusCode = response.code,
                        message = msg
                    )
                }
            }
        } catch (e: Exception) {
            val elapsed = System.currentTimeMillis() - start
            val detail = when (e) {
                is UnknownHostException, is ConnectException -> "Sunucuya ulaşılamadı. Adresi ve bağlantıyı kontrol edin."
                is SocketTimeoutException -> "Bağlantı zaman aşımına uğradı."
                is IllegalArgumentException -> "Geçersiz sunucu adresi."
                else -> e.localizedMessage ?: "Bilinmeyen bağlantı hatası."
            }
            ConnectionTestResult(
                success = false,
                latencyMs = elapsed,
                message = detail
            )
        }
    }

    private fun buildChatRequestBody(
        config: ServerConfig,
        history: List<ChatMessage>
    ): JSONObject {
        val messagesArray = JSONArray()

        if (config.systemPrompt.isNotBlank()) {
            messagesArray.put(
                JSONObject()
                    .put("role", "system")
                    .put("content", config.systemPrompt.trim())
            )
        }

        history
            .filter { !it.isError && it.content.isNotBlank() }
            .forEach { msg ->
                val roleStr = when (msg.role) {
                    MessageRole.USER -> "user"
                    MessageRole.ASSISTANT -> "assistant"
                    MessageRole.SYSTEM -> "system"
                }
                messagesArray.put(
                    JSONObject()
                        .put("role", roleStr)
                        .put("content", msg.content)
                )
            }

        return JSONObject().apply {
            if (config.modelName.isNotBlank()) {
                put("model", config.modelName.trim())
            }
            put("messages", messagesArray)
            put("stream", true)
            if (config.apiFormat == ApiFormat.OLLAMA) {
                put("options", JSONObject().put("temperature", config.temperature.toDouble()))
            } else {
                put("temperature", config.temperature.toDouble())
            }
        }
    }

    private fun extractOpenAiToken(jsonText: String): String? = runCatching {
        val obj = JSONObject(jsonText)
        val choices = obj.optJSONArray("choices") ?: return@runCatching null
        val first = choices.optJSONObject(0) ?: return@runCatching null
        val delta = first.optJSONObject("delta")
        if (delta != null && delta.has("content") && !delta.isNull("content")) {
            return@runCatching delta.optString("content")
        }
        val message = first.optJSONObject("message")
        if (message != null && message.has("content") && !message.isNull("content")) {
            return@runCatching message.optString("content")
        }
        null
    }.getOrNull()

    private fun extractOllamaToken(jsonText: String): Pair<String?, Boolean> = runCatching {
        val obj = JSONObject(jsonText)
        val done = obj.optBoolean("done", false)
        val message = obj.optJSONObject("message")
        val content = message?.optString("content")
            ?.takeIf { it.isNotEmpty() }
            ?: obj.optString("response").takeIf { it.isNotEmpty() }
        content to done
    }.getOrDefault(null to false)

    private fun extractGenericToken(jsonText: String): String? = runCatching {
        val obj = JSONObject(jsonText)
        obj.optString("content").takeIf { it.isNotEmpty() }
            ?: obj.optString("text").takeIf { it.isNotEmpty() }
            ?: obj.optString("response").takeIf { it.isNotEmpty() }
            ?: obj.optString("token").takeIf { it.isNotEmpty() }
    }.getOrNull()

    private fun extractModels(rawJson: String, format: ApiFormat): List<String> = runCatching {
        val obj = JSONObject(rawJson)
        val list = mutableListOf<String>()
        if (format == ApiFormat.OLLAMA) {
            val models = obj.optJSONArray("models")
            if (models != null) {
                for (i in 0 until models.length()) {
                    models.optJSONObject(i)?.optString("name")
                        ?.takeIf { it.isNotBlank() }
                        ?.let(list::add)
                }
            }
        } else {
            val data = obj.optJSONArray("data")
            if (data != null) {
                for (i in 0 until data.length()) {
                    data.optJSONObject(i)?.optString("id")
                        ?.takeIf { it.isNotBlank() }
                        ?.let(list::add)
                }
            }
        }
        list.take(12)
    }.getOrDefault(emptyList())

    private fun classifyHttpError(code: Int, detail: String?): AppError = when (code) {
        401, 403 -> AppError.Unauthorized
        429 -> AppError.RateLimited
        in 500..599 -> AppError.ServerError(code, detail)
        else -> AppError.HttpError(code, detail)
    }

    private fun classifyException(e: Exception): AppError = when (e) {
        is UnknownHostException, is ConnectException -> AppError.NoConnection
        is SocketTimeoutException -> AppError.Timeout
        is IOException -> AppError.NoConnection
        else -> AppError.Unknown(e.localizedMessage)
    }
}
