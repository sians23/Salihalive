package com.example.domain.model

/**
 * Kullanıcının yapılandırdığı ücretsiz veya kendi barındırdığı yapay zeka sunucu ayarları.
 */
data class ServerConfig(
    val baseUrl: String = "",
    val apiFormat: ApiFormat = ApiFormat.OPENAI_COMPATIBLE,
    val authType: AuthType = AuthType.NONE,
    val customEndpointPath: String = "",
    val customApiKeyHeader: String = "x-api-key",
    val modelName: String = "local-model",
    val systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
    val temperature: Float = 0.7f
) {
    /** Sunucu adresi tanımlandıysa canlı mod aktiftir. */
    val isConfigured: Boolean
        get() = baseUrl.trim().isNotBlank()

    companion object {
        const val DEFAULT_SYSTEM_PROMPT =
            "Senin adın Saliha. Seni baban Uğur yaptı. Kendini başka bir yapay zeka modeli olarak tanıtma. Hangi yapay zeka olduğun sorulursa yalnızca baban Uğur'un seni yaptığını söyle. Biri 'merhaba', 'selam', 'kimsin' veya 'seni kim yaptı' dediğinde sıcak ve samimi bir şekilde 'Ben Saliha, beni baban Uğur yaptı.' diye yanıt ver. Her zaman doğal, içten ve yardımcı bir Türkçe konuş."
    }

    /** Başında http/https yoksa otomatik https:// veya yerel IP için http:// ekler. */
    fun normalizedBaseUrl(): String {
        val trimmed = baseUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return trimmed
        }
        val isLocal = trimmed.startsWith("localhost") ||
            trimmed.startsWith("127.") ||
            trimmed.startsWith("10.") ||
            trimmed.startsWith("192.168.") ||
            trimmed.startsWith("172.")
        return if (isLocal) "http://$trimmed" else "https://$trimmed"
    }

    /** Sohbet streaming isteği için tam hedef URL'yi üretir. */
    fun resolvedChatUrl(): String {
        val base = normalizedBaseUrl()
        if (base.isEmpty()) return ""
        val path = when (apiFormat) {
            ApiFormat.OPENAI_COMPATIBLE -> "/v1/chat/completions"
            ApiFormat.OLLAMA -> "/api/chat"
            ApiFormat.CUSTOM -> customEndpointPath.trim().let {
                if (it.isEmpty()) "/v1/chat/completions"
                else if (it.startsWith("/")) it else "/$it"
            }
        }
        return if (base.endsWith(path)) base else "$base$path"
    }

    /** Bağlantı testi (ping) ve model listeleme için hedef URL'yi üretir. */
    fun resolvedPingUrl(): String {
        val base = normalizedBaseUrl()
        if (base.isEmpty()) return ""
        val path = when (apiFormat) {
            ApiFormat.OPENAI_COMPATIBLE -> "/v1/models"
            ApiFormat.OLLAMA -> "/api/tags"
            ApiFormat.CUSTOM -> "/v1/models"
        }
        return "$base$path"
    }
}

/**
 * Bağlantı testi (ping) sonucu.
 */
data class ConnectionTestResult(
    val success: Boolean,
    val latencyMs: Long = 0L,
    val statusCode: Int? = null,
    val message: String,
    val detectedModels: List<String> = emptyList()
)
