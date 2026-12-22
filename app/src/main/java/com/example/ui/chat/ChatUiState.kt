package com.example.ui.chat

import com.example.R
import com.example.domain.model.ChatMessage
import com.example.domain.model.ConnectionTestResult
import com.example.domain.model.Conversation
import com.example.domain.model.MessageRole
import com.example.domain.model.ServerConfig
import com.example.domain.model.SuggestionIconType
import com.example.domain.model.SuggestionPrompt
import com.example.ui.voice.GeminiLiveVoices
import com.example.ui.voice.VoicePhase

/**
 * Sohbet ekranının anlık arayüz durumu.
 */
data class ChatUiState(
    val conversationId: String? = null,
    val conversationTitle: String = "",
    val conversationCreatedAt: Long = 0L,
    val modelLabel: String = "Hazır",
    val isLiveServer: Boolean = false,
    val serverConfig: ServerConfig = ServerConfig(),
    val isTestingConnection: Boolean = false,
    val connectionTestResult: ConnectionTestResult? = null,
    val messages: List<ChatMessage> = emptyList(),
    val conversations: List<Conversation> = emptyList(),
    val isLoadingHistory: Boolean = true,
    val historySearchQuery: String = "",
    val inputText: String = "",
    val attachedImageUri: String? = null,
    val isGenerating: Boolean = false,
    val isThinking: Boolean = false,
    val editingMessageId: String? = null,
    val liveBackendUrl: String = "",
    val liveVoiceName: String = GeminiLiveVoices.DEFAULT,
    val voicePhase: VoicePhase = VoicePhase.IDLE,
    val voiceAudioLevel: Float = 0f,
    val voiceLiveTranscript: String = "",
    val voiceCaption: String = "",
    val voiceSessionError: String? = null,
    val voiceSessionWarning: String? = null
)

/**
 * Aşama 3 önizlemesi için sahte öneri kartları ve örnek sohbet verileri.
 */
object SampleChatData {

    val suggestions = listOf(
        SuggestionPrompt(
            id = "code",
            titleRes = R.string.suggestion_code_title,
            subtitleRes = R.string.suggestion_code_subtitle,
            promptRes = R.string.suggestion_code_prompt,
            iconType = SuggestionIconType.CODE
        ),
        SuggestionPrompt(
            id = "compare",
            titleRes = R.string.suggestion_compare_title,
            subtitleRes = R.string.suggestion_compare_subtitle,
            promptRes = R.string.suggestion_compare_prompt,
            iconType = SuggestionIconType.COMPARE
        ),
        SuggestionPrompt(
            id = "arch",
            titleRes = R.string.suggestion_plan_title,
            subtitleRes = R.string.suggestion_plan_subtitle,
            promptRes = R.string.suggestion_plan_prompt,
            iconType = SuggestionIconType.ARCHITECTURE
        ),
        SuggestionPrompt(
            id = "write",
            titleRes = R.string.suggestion_write_title,
            subtitleRes = R.string.suggestion_write_subtitle,
            promptRes = R.string.suggestion_write_prompt,
            iconType = SuggestionIconType.WRITE
        )
    )

    val demoConversationTitle = "Kotlin Flow & Mimari Özeti"

    val demoMessages: List<ChatMessage> = listOf(
        ChatMessage(
            id = "demo-1",
            role = MessageRole.USER,
            content = "Android'de SSE streaming yanıtlarını Compose arayüzüne nasıl akıcı şekilde bağlayabilirim?",
            timestamp = System.currentTimeMillis() - 180_000L
        ),
        ChatMessage(
            id = "demo-2",
            role = MessageRole.ASSISTANT,
            content = """
                Harika bir soru! **OkHttp** + **Kotlin Flow** birleşimiyle token token gelen yanıtları sıfır takılmayla arayüze aktarabilirsiniz.

                ### Önerilen Mimari

                - **Ağ katmanı (`data/remote/sse`)**: `callbackFlow` veya `BufferedSource` ile gelen `data: {...}` satırlarını ayrıştırır.
                - **Repository**: Her yeni token'ı `Flow<String>` olarak yayar ve iptal edildiğinde bağlantıyı anında kapatır.
                - **ViewModel**: `StateFlow` üzerindeki son mesajın içeriğini güncelleyerek Compose yeniden çizimini tetikler.

                ### Örnek Akış Fonksiyonu

                ```kotlin
                // Token bazlı akış örneği
                fun streamTokens(prompt: String): Flow<String> = flow {
                    val tokens = listOf("Merhaba", " dünya", "!")
                    for (token in tokens) {
                        emit(token)
                        delay(45)
                    }
                }
                ```

                ### Katman Karşılaştırması

                | Katman | Sorumluluk | Kullanılan Teknoloji |
                | --- | --- | --- |
                | Data | Sunucu & Room | OkHttp, Retrofit, Room |
                | Domain | İş mantığı | Saf Kotlin, Flow |
                | UI | Görünüm & Animasyon | Jetpack Compose, M3 |

                Daha fazla bilgi için [Kotlin Flow dokümantasyonuna](https://kotlinlang.org/docs/flow.html) göz atabilirsiniz.
            """.trimIndent(),
            timestamp = System.currentTimeMillis() - 160_000L
        )
    )

    fun buildSimulatedResponse(prompt: String): String {
        val lower = prompt.lowercase()
        return when {
            lower.contains("merhaba") || lower.contains("selam") || lower.contains("hey") ||
                lower.contains("kimsin") || lower.contains("adın ne") || lower.contains("kim yaptı") ||
                lower.contains("hello") || lower.contains("who are you") ->
                "Merhaba! Ben **Saliha**, beni baban **Uğur** yaptı. Bugün sana nasıl yardımcı olabilirim?"

            lower.contains("tablo") || lower.contains("room") || lower.contains("table") -> """
                ## Room vs DataStore Karşılaştırması

                İhtiyacınıza göre doğru depolama katmanını seçmek performans ve bakım açısından kritik önem taşır:

                | Özellik | Room Database | Preferences DataStore |
                | --- | --- | --- |
                | Kullanım alanı | İlişkisel & büyük listeler | Küçük ayarlar & bayraklar |
                | Sorgu desteği | SQL + index + arama | Anahtar–değer (key-value) |
                | Reaktif akış | `Flow<List<T>>` | `Flow<Preferences>` |
                | İdeal örnek | Sohbet geçmişi | Tema, model, temperature |

                **Özet öneri:** Sohbet geçmişini **Room** içinde, sunucu adresi ve tema ayarlarını **DataStore** içinde saklayın. Gemini API anahtarı yalnızca sunucu tarafında tutulmalı; uygulama kısa ömürlü oturum token'ı kullanmalıdır.
            """.trimIndent()

            lower.contains("flow") || lower.contains("kotlin") || lower.contains("kod") || lower.contains("code") -> """
                ## Kotlin Flow ile Geri Sayım Sayacı

                Aşağıda yaşam döngüsüne duyarlı, iptal edilebilir basit bir geri sayım `Flow` örneği bulabilirsiniz:

                ```kotlin
                // 5'ten geriye saniyede bir sayı yayar
                fun countdown(seconds: Int): Flow<Int> = flow {
                    for (remaining in seconds downTo 0) {
                        emit(remaining)
                        delay(1000L)
                    }
                }.flowOn(Dispatchers.Default)
                ```

                ### Nasıl Çalışır?

                1. `flow { ... }` bloğu **soğuk (cold)** bir akıştır; yalnızca toplandığında çalışır.
                2. `emit(remaining)` her saniye UI katmanına yeni değeri gönderir.
                3. Kullanıcı ekranı kapattığında veya **Durdur** butonuna bastığında `coroutine` iptal edilir.
            """.trimIndent()

            lower.contains("mimari") || lower.contains("clean") || lower.contains("architecture") -> """
                ## MVVM + Clean Architecture Katmanları

                Büyük ve sürdürülebilir bir Android uygulaması için sorumlulukları 3 net katmana ayırıyoruz:

                - **Data Katmanı**: `Room` veritabanı, `DataStore` tercihleri, `Retrofit`/`OkHttp` SSE istemcisi ve Repository implementasyonları.
                - **Domain Katmanı**: Saf Kotlin modelleri (`ChatMessage`, `Conversation`), Repository arayüzleri ve `UseCase` sınıfları.
                - **UI Katmanı**: `Jetpack Compose` ekranları, `ViewModel` durum yönetimi (`StateFlow`) ve animasyonlu bileşenler.

                > Bu ayrım sayesinde *Aşama 4*'te sahte veriyi gerçek sunucu akışıyla değiştirirken UI koduna dokunmamız gerekmez.
            """.trimIndent()

            else -> """
                Mesajınız alındı! İşte kısa bir yanıt taslağı:

                ### Özet

                - **İstek:** "$prompt"
                - **Durum:** Aşama 3 arayüz simülasyonu aktif.
                - **Sonraki adım:** *Aşama 4*'te bu alan doğrudan kendi sunucunuzun **SSE streaming** çıktısıyla beslenecek.

                Herhangi bir **Markdown** biçimi, *italik vurgu*, `satır içi kod` veya kod bloğu akıcı şekilde görüntülenecektir.
            """.trimIndent()
        }
    }
}
