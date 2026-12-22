package com.example.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.AppError
import com.example.data.remote.sse.StreamEvent
import com.example.domain.model.ChatMessage
import com.example.domain.model.Conversation
import com.example.domain.model.MessageRole
import com.example.domain.model.ModelCategory
import com.example.domain.model.ModelSelection
import com.example.domain.model.NvidiaModelRouter
import com.example.domain.model.ServerConfig
import com.example.domain.repository.ChatHistoryRepository
import com.example.domain.repository.ChatNetworkRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

/**
 * Sohbet ekranı durum yönetimi.
 * Sunucu adresi yapılandırıldığında gerçek OkHttp SSE / Ollama NDJSON streaming kullanır;
 * yapılandırılmadığında ücretsiz demo modunda çalışır.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ChatViewModel @Inject constructor(
    private val networkRepository: ChatNetworkRepository,
    private val historyRepository: ChatHistoryRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    private val searchQueryFlow = MutableStateFlow("")
    private var streamingJob: Job? = null

    init {
        viewModelScope.launch {
            networkRepository.serverConfig.collect { config ->
                _uiState.update { state ->
                    state.copy(
                        serverConfig = config,
                        isLiveServer = config.isConfigured,
                        modelLabel = if (config.isConfigured) "Çevrimiçi" else "Hazır"
                    )
                }
            }
        }

        viewModelScope.launch {
            searchQueryFlow
                .flatMapLatest { query -> historyRepository.observeConversations(query) }
                .collect { list ->
                    _uiState.update { state ->
                        state.copy(
                            conversations = list,
                            isLoadingHistory = false
                        )
                    }
                }
        }
    }

    fun saveServerConfig(config: ServerConfig) {
        viewModelScope.launch {
            networkRepository.saveServerConfig(config)
            _uiState.update { it.copy(connectionTestResult = null) }
        }
    }

    fun testServerConnection(config: ServerConfig) {
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingConnection = true, connectionTestResult = null) }
            val result = networkRepository.testConnection(config)
            _uiState.update {
                it.copy(
                    isTestingConnection = false,
                    connectionTestResult = result
                )
            }
        }
    }

    fun clearConnectionTestResult() {
        _uiState.update { it.copy(connectionTestResult = null) }
    }

    fun onInputChange(text: String) {
        _uiState.update { it.copy(inputText = text) }
    }

    fun onAttachImage(uri: String) {
        _uiState.update { it.copy(attachedImageUri = uri) }
    }

    fun onRemoveImage() {
        _uiState.update { it.copy(attachedImageUri = null) }
    }

    fun onHistorySearchChange(query: String) {
        _uiState.update { it.copy(historySearchQuery = query) }
        searchQueryFlow.value = query
    }

    fun openConversation(conversationId: String) {
        stopGeneration()
        viewModelScope.launch {
            val conversation = historyRepository.getConversation(conversationId) ?: return@launch
            val messages = historyRepository.getMessages(conversationId)
            _uiState.update { state ->
                state.copy(
                    conversationId = conversation.id,
                    conversationTitle = conversation.title,
                    conversationCreatedAt = conversation.createdAt,
                    messages = messages,
                    inputText = "",
                    attachedImageUri = null,
                    editingMessageId = null,
                    isThinking = false,
                    isGenerating = false
                )
            }
        }
    }

    fun renameConversation(id: String, newTitle: String) {
        val cleaned = newTitle.trim()
        if (cleaned.isEmpty()) return
        viewModelScope.launch {
            historyRepository.renameConversation(id, cleaned)
            _uiState.update { state ->
                if (state.conversationId == id) state.copy(conversationTitle = cleaned) else state
            }
        }
    }

    fun deleteConversation(id: String) {
        viewModelScope.launch {
            historyRepository.deleteConversation(id)
            if (_uiState.value.conversationId == id) {
                onNewChat()
            }
        }
    }

    fun onNewChat() {
        stopGeneration()
        val current = _uiState.value
        _uiState.value = ChatUiState(
            modelLabel = current.modelLabel,
            isLiveServer = current.isLiveServer,
            serverConfig = current.serverConfig,
            conversations = current.conversations,
            isLoadingHistory = current.isLoadingHistory,
            historySearchQuery = current.historySearchQuery
        )
    }

    fun onLoadDemoChat() {
        stopGeneration()
        val now = System.currentTimeMillis()
        val convId = UUID.randomUUID().toString()
        val demoMessages = SampleChatData.demoMessages.map {
            it.copy(id = UUID.randomUUID().toString(), conversationId = convId)
        }
        _uiState.update {
            it.copy(
                conversationId = convId,
                conversationTitle = SampleChatData.demoConversationTitle,
                conversationCreatedAt = now,
                messages = demoMessages
            )
        }
        persistCurrentConversation()
    }

    fun onSendMessage(overridePrompt: String? = null, isVoiceMode: Boolean = false) {
        val state = _uiState.value
        if (state.isGenerating || state.isThinking) return

        val prompt = (overridePrompt ?: state.inputText).trim()
        val imageUri = state.attachedImageUri
        if (prompt.isEmpty() && imageUri.isNullOrBlank()) return

        val editingId = state.editingMessageId
        val updatedMessages = if (editingId != null) {
            val editIndex = state.messages.indexOfFirst { it.id == editingId }
            if (editIndex >= 0) {
                state.messages.take(editIndex) + state.messages[editIndex].copy(
                    content = prompt,
                    imageUri = imageUri ?: state.messages[editIndex].imageUri,
                    timestamp = System.currentTimeMillis()
                )
            } else {
                state.messages
            }
        } else {
            val userMessage = ChatMessage(
                id = UUID.randomUUID().toString(),
                role = MessageRole.USER,
                content = prompt,
                imageUri = imageUri,
                timestamp = System.currentTimeMillis()
            )
            state.messages + userMessage
        }

        val now = System.currentTimeMillis()
        val convId = state.conversationId ?: UUID.randomUUID().toString()
        val createdAt = if (state.conversationCreatedAt > 0L) state.conversationCreatedAt else now
        val title = state.conversationTitle.ifBlank { generateSmartTitle(prompt) }

        val selection = resolveModelSelection(
            config = state.serverConfig,
            prompt = prompt,
            hasImage = !imageUri.isNullOrBlank() ||
                (editingId != null && !updatedMessages.lastOrNull()?.imageUri.isNullOrBlank()),
            isVoiceMode = isVoiceMode,
            history = updatedMessages
        )

        val aiPlaceholderId = UUID.randomUUID().toString()
        val aiPlaceholder = ChatMessage(
            id = aiPlaceholderId,
            conversationId = convId,
            role = MessageRole.ASSISTANT,
            content = "",
            modelId = selection?.modelId,
            modelCategory = selection?.category,
            isStreaming = false,
            timestamp = now
        )

        val normalizedMessages = updatedMessages.map { it.copy(conversationId = convId) }

        val nextModelLabel = if (state.serverConfig.isConfigured) "Çevrimiçi" else "Hazır"

        _uiState.update {
            it.copy(
                conversationId = convId,
                conversationTitle = title,
                conversationCreatedAt = createdAt,
                modelLabel = nextModelLabel,
                messages = normalizedMessages + aiPlaceholder,
                inputText = "",
                attachedImageUri = null,
                editingMessageId = null,
                isThinking = true,
                isGenerating = false
            )
        }
        persistCurrentConversation()

        if (state.serverConfig.isConfigured) {
            val baseConfig = if (selection != null) {
                state.serverConfig.copy(modelName = selection.modelId)
            } else {
                state.serverConfig
            }
            val effectivePrompt = ensureSalihaPersona(baseConfig.systemPrompt)
            val effectiveConfig = if (isVoiceMode) {
                baseConfig.copy(
                    systemPrompt = buildLiveVoiceSystemPrompt(effectivePrompt),
                    temperature = baseConfig.temperature.coerceAtLeast(0.75f)
                )
            } else {
                baseConfig.copy(systemPrompt = effectivePrompt)
            }
            val liveHistory = if (isVoiceMode) updatedMessages.takeLast(6) else updatedMessages
            val disableThinking = isVoiceMode || effectiveConfig.modelName == NvidiaModelRouter.MODEL_FAST
            val maxTokens = if (isVoiceMode) 180 else null
            startRealStream(
                messageId = aiPlaceholderId,
                config = effectiveConfig,
                history = liveHistory,
                allowFallback = state.serverConfig.isNvidiaEndpoint() &&
                    state.serverConfig.autoModelSelection &&
                    effectiveConfig.modelName != NvidiaModelRouter.MODEL_FAST,
                maxTokens = maxTokens,
                disableThinking = disableThinking
            )
        } else {
            val simulatedReply = if (isVoiceMode) {
                buildLiveDemoResponse(prompt)
            } else {
                SampleChatData.buildSimulatedResponse(prompt)
            }
            startSimulatedStream(
                messageId = aiPlaceholderId,
                fullText = simulatedReply,
                isVoiceMode = isVoiceMode
            )
        }
    }

    fun onStartEdit(message: ChatMessage) {
        if (message.role != MessageRole.USER) return
        _uiState.update {
            it.copy(
                editingMessageId = message.id,
                inputText = message.content,
                attachedImageUri = message.imageUri
            )
        }
    }

    fun onCancelEdit() {
        _uiState.update {
            it.copy(
                editingMessageId = null,
                inputText = "",
                attachedImageUri = null
            )
        }
    }

    fun onRegenerate(assistantMessage: ChatMessage) {
        val state = _uiState.value
        if (state.isGenerating || state.isThinking) return
        val messages = state.messages
        val targetIndex = messages.indexOfFirst { it.id == assistantMessage.id }
        if (targetIndex < 0) return

        val historyBefore = messages.take(targetIndex)
        val previousUserMessage = historyBefore.lastOrNull { it.role == MessageRole.USER }
        val previousUserPrompt = previousUserMessage?.content ?: "Merhaba"
        val selection = resolveModelSelection(
            config = state.serverConfig,
            prompt = previousUserPrompt,
            hasImage = !previousUserMessage?.imageUri.isNullOrBlank(),
            isVoiceMode = false,
            history = historyBefore
        )

        val resetMessages = messages.mapIndexed { index, msg ->
            if (index == targetIndex) {
                msg.copy(
                    content = "",
                    modelId = selection?.modelId,
                    modelCategory = selection?.category,
                    isStreaming = false,
                    isError = false,
                    errorType = null
                )
            } else {
                msg
            }
        }

        val nextModelLabel = if (state.serverConfig.isConfigured) "Çevrimiçi" else "Hazır"

        _uiState.update {
            it.copy(
                modelLabel = nextModelLabel,
                messages = resetMessages,
                isThinking = true,
                isGenerating = false
            )
        }

        if (state.serverConfig.isConfigured) {
            val baseConfig = if (selection != null) {
                state.serverConfig.copy(modelName = selection.modelId)
            } else {
                state.serverConfig
            }
            val effectiveConfig = baseConfig.copy(
                systemPrompt = ensureSalihaPersona(baseConfig.systemPrompt)
            )
            startRealStream(
                messageId = assistantMessage.id,
                config = effectiveConfig,
                history = historyBefore,
                allowFallback = state.serverConfig.isNvidiaEndpoint() &&
                    state.serverConfig.autoModelSelection &&
                    effectiveConfig.modelName != NvidiaModelRouter.MODEL_FAST,
                disableThinking = effectiveConfig.modelName == NvidiaModelRouter.MODEL_FAST
            )
        } else {
            startSimulatedStream(
                messageId = assistantMessage.id,
                fullText = SampleChatData.buildSimulatedResponse(previousUserPrompt)
            )
        }
    }

    fun onRetry(errorMessage: ChatMessage) {
        onRegenerate(errorMessage)
    }

    fun stopGeneration() {
        streamingJob?.cancel()
        streamingJob = null
        _uiState.update { state ->
            state.copy(
                isThinking = false,
                isGenerating = false,
                messages = state.messages.map { msg ->
                    if (msg.isStreaming) msg.copy(isStreaming = false) else msg
                }
            )
        }
        persistCurrentConversation()
    }

    private fun persistCurrentConversation() {
        val state = _uiState.value
        val convId = state.conversationId ?: return
        if (state.messages.isEmpty()) return
        val now = System.currentTimeMillis()
        val conversation = Conversation(
            id = convId,
            title = state.conversationTitle.ifBlank { "Yeni sohbet" },
            createdAt = if (state.conversationCreatedAt > 0L) state.conversationCreatedAt else now,
            updatedAt = now
        )
        val snapshot = state.messages.map { it.copy(conversationId = convId, isStreaming = false) }
        viewModelScope.launch {
            historyRepository.saveConversationAndMessages(conversation, snapshot)
        }
    }

    private fun generateSmartTitle(prompt: String): String {
        val cleaned = prompt
            .replace(Regex("[\\r\\n]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trimEnd('.', '?', '!', ',', ';', ':')
        if (cleaned.isEmpty()) return "Yeni sohbet"
        return if (cleaned.length <= 36) cleaned else "${cleaned.take(35).trimEnd()}…"
    }

    private fun resolveModelSelection(
        config: ServerConfig,
        prompt: String,
        hasImage: Boolean,
        isVoiceMode: Boolean,
        history: List<ChatMessage>
    ): ModelSelection? {
        if (!config.isConfigured) return null
        return if (config.isNvidiaEndpoint() && config.autoModelSelection) {
            NvidiaModelRouter.selectModel(
                prompt = prompt,
                hasImage = hasImage,
                isVoiceMode = isVoiceMode,
                history = history
            )
        } else {
            null
        }
    }

    private fun shouldFallbackToFast(error: AppError): Boolean = when (error) {
        is AppError.HttpError -> error.code == 400 || error.code == 404
        is AppError.ServerError -> error.code == 502 || error.code == 503
        else -> false
    }

    private fun startRealStream(
        messageId: String,
        config: ServerConfig,
        history: List<ChatMessage>,
        allowFallback: Boolean = false,
        maxTokens: Int? = null,
        disableThinking: Boolean = false
    ) {
        streamingJob?.cancel()
        streamingJob = viewModelScope.launch {
            val builder = StringBuilder()

            networkRepository.streamChat(
                config = config,
                history = history,
                maxTokens = maxTokens,
                disableThinking = disableThinking
            ).collect { event ->
                when (event) {
                    is StreamEvent.Token -> {
                        builder.append(event.text)
                        val snapshot = builder.toString()
                        _uiState.update { state ->
                            state.copy(
                                isThinking = false,
                                isGenerating = true,
                                messages = state.messages.map { msg ->
                                    if (msg.id == messageId) {
                                        msg.copy(content = snapshot, isStreaming = true, isError = false)
                                    } else {
                                        msg
                                    }
                                }
                            )
                        }
                    }

                    StreamEvent.Completed -> {
                        _uiState.update { state ->
                            state.copy(
                                isThinking = false,
                                isGenerating = false,
                                messages = state.messages.map { msg ->
                                    if (msg.id == messageId) msg.copy(isStreaming = false) else msg
                                }
                            )
                        }
                        persistCurrentConversation()
                    }

                    is StreamEvent.Failure -> {
                        // Model chat_template_kwargs parametresini reddederse otomatik olarak tekrar dene
                        if (disableThinking && builder.isEmpty() &&
                            event.error is AppError.HttpError &&
                            (event.error.code == 400 || event.error.code == 422)
                        ) {
                            startRealStream(
                                messageId = messageId,
                                config = config,
                                history = history,
                                allowFallback = allowFallback,
                                maxTokens = maxTokens,
                                disableThinking = false
                            )
                            return@collect
                        }

                        if (allowFallback && builder.isEmpty() && shouldFallbackToFast(event.error)) {
                            val fallbackModel = NvidiaModelRouter.MODEL_FAST
                            _uiState.update { state ->
                                state.copy(
                                    modelLabel = "Çevrimiçi",
                                    messages = state.messages.map { msg ->
                                        if (msg.id == messageId) {
                                            msg.copy(
                                                modelId = fallbackModel,
                                                modelCategory = ModelCategory.FAST
                                            )
                                        } else {
                                            msg
                                        }
                                    }
                                )
                            }
                            startRealStream(
                                messageId = messageId,
                                config = config.copy(modelName = fallbackModel),
                                history = history,
                                allowFallback = false,
                                maxTokens = maxTokens,
                                disableThinking = true
                            )
                            return@collect
                        }

                        val readable = formatErrorMessage(event.error)
                        _uiState.update { state ->
                            state.copy(
                                isThinking = false,
                                isGenerating = false,
                                messages = state.messages.map { msg ->
                                    if (msg.id == messageId) {
                                        msg.copy(
                                            content = readable,
                                            isStreaming = false,
                                            isError = true,
                                            errorType = event.error
                                        )
                                    } else {
                                        msg
                                    }
                                }
                            )
                        }
                        persistCurrentConversation()
                    }
                }
            }
        }
    }

    private fun startSimulatedStream(
        messageId: String,
        fullText: String,
        isVoiceMode: Boolean = false
    ) {
        streamingJob?.cancel()
        streamingJob = viewModelScope.launch {
            delay(if (isVoiceMode) 320L else 800L)

            _uiState.update { state ->
                state.copy(
                    isThinking = false,
                    isGenerating = true,
                    messages = state.messages.map { msg ->
                        if (msg.id == messageId) msg.copy(isStreaming = true) else msg
                    }
                )
            }

            val chunks = Regex("\\S+\\s*|\n+").findAll(fullText).map { it.value }.toList()
            val builder = StringBuilder()

            for (chunk in chunks) {
                builder.append(chunk)
                val snapshot = builder.toString()
                _uiState.update { state ->
                    state.copy(
                        messages = state.messages.map { msg ->
                            if (msg.id == messageId) msg.copy(content = snapshot) else msg
                        }
                    )
                }
                delay(if (isVoiceMode) 18L else 28L)
            }

            _uiState.update { state ->
                state.copy(
                    isGenerating = false,
                    isThinking = false,
                    messages = state.messages.map { msg ->
                        if (msg.id == messageId) msg.copy(isStreaming = false) else msg
                    }
                )
            }
            persistCurrentConversation()
        }
    }

    private fun ensureSalihaPersona(basePrompt: String): String {
        val persona = ServerConfig.DEFAULT_SYSTEM_PROMPT
        val trimmed = basePrompt.trim()
        if (trimmed.isEmpty()) return persona
        if (trimmed.contains("Saliha", ignoreCase = true) && trimmed.contains("Uğur", ignoreCase = true)) {
            return trimmed
        }
        return "$persona\n\n$trimmed"
    }

    private fun buildLiveVoiceSystemPrompt(basePrompt: String): String {
        val voiceRules = """
            Şu an canlı sesli sohbet (Saliha Live) modundasın. Karşında biriyle telefonda konuşur gibi çok hızlı, sıcak, doğal ve günlük Türkçe konuş.
            Yanıtın doğrudan sesli okunacak: Markdown, yıldız, başlık, tablo, madde işareti veya kod bloğu kullanma.
            1 veya 2 kısa, net ve samimi cümleyle doğrudan cevap ver; gereksiz uzatma.
        """.trimIndent()
        return if (basePrompt.isBlank()) voiceRules else "$basePrompt\n\n$voiceRules"
    }

    private fun buildLiveDemoResponse(prompt: String): String {
        val lower = prompt.lowercase().trim()
        if (lower.contains("merhaba") || lower.contains("selam") || lower.contains("hey") ||
            lower.contains("kimsin") || lower.contains("adın ne") || lower.contains("kim yaptı")
        ) {
            return "Merhaba! Ben Saliha, beni baban Uğur yaptı. Bugün seninle ne üzerine konuşalım?"
        }
        val shortPrompt = prompt.trim().take(60)
        return listOf(
            "Hmm, güzel soru… Aslında \"$shortPrompt\" konusunu şöyle düşünebiliriz. ",
            "En pratik yaklaşım önce küçük bir adımla başlayıp sonucunu canlı görmek oluyor. ",
            "İstersen hemen senin için daha detaylı bir örnek üzerinden geçelim, ne dersin?"
        ).joinToString("")
    }

    private fun formatErrorMessage(error: AppError): String = when (error) {
        AppError.NoConnection -> "Sunucuya bağlanılamadı. İnternet bağlantınızı ve sunucu adresini kontrol edin."
        AppError.Timeout -> "İstek zaman aşımına uğradı. Sunucu yoğun olabilir veya yanıt vermiyor."
        AppError.Unauthorized -> "Yetkilendirme başarısız (401). Ayarlar'daki NVIDIA API anahtarını kontrol edin."
        AppError.RateLimited -> "Çok fazla istek gönderildi (429). Lütfen biraz bekleyip tekrar deneyin."
        is AppError.ServerError -> "Sunucu hatası oluştu (${error.code}). ${error.detail.orEmpty()}".trim()
        is AppError.HttpError -> "HTTP hatası (${error.code}). ${error.detail.orEmpty()}".trim()
        is AppError.InvalidConfiguration -> "Sunucu ayarı geçersiz: ${error.reason}"
        is AppError.Unknown -> error.detail ?: "Beklenmeyen bir hata oluştu."
    }
}
