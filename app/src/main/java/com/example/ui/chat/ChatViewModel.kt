package com.example.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.AppError
import com.example.data.local.preferences.SettingsDataStore
import com.example.data.remote.sse.StreamEvent
import com.example.domain.model.ChatMessage
import com.example.domain.model.Conversation
import com.example.domain.model.MessageRole
import com.example.domain.model.ServerConfig
import com.example.domain.repository.ChatHistoryRepository
import com.example.domain.repository.ChatNetworkRepository
import com.example.ui.voice.GeminiLiveSessionManager
import com.example.ui.voice.VoicePhase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

/**
 * Sohbet ekranı durum yönetimi.
 * Metin sohbeti yerel/özel sunucuları, sesli sohbet Gemini Live'ı kullanır.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ChatViewModel @Inject constructor(
    private val networkRepository: ChatNetworkRepository,
    private val historyRepository: ChatHistoryRepository,
    private val settingsDataStore: SettingsDataStore,
    private val liveSessionManager: GeminiLiveSessionManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    private val searchQueryFlow = MutableStateFlow("")
    private var streamingJob: Job? = null

    init {
        viewModelScope.launch {
            combine(
                networkRepository.serverConfig,
                settingsDataStore.liveBackendUrlFlow,
                settingsDataStore.liveVoiceNameFlow
            ) { config, backendUrl, voiceName ->
                Triple(config, backendUrl, voiceName)
            }.collect { (config, backendUrl, voiceName) ->
                _uiState.update { state ->
                    state.copy(
                        serverConfig = config,
                        isLiveServer = config.isConfigured,
                        modelLabel = if (config.isConfigured) "Çevrimiçi" else "Hazır",
                        liveBackendUrl = backendUrl,
                        liveVoiceName = voiceName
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

    fun startLiveVoice() {
        val state = _uiState.value
        _uiState.update {
            it.copy(
                voicePhase = VoicePhase.THINKING,
                voiceLiveTranscript = "",
                voiceCaption = "",
                voiceSessionError = null,
                voiceSessionWarning = null
            )
        }
        liveSessionManager.start(
            backendUrl = state.liveBackendUrl,
            voiceName = state.liveVoiceName,
            history = state.messages.takeLast(10),
            listener = object : GeminiLiveSessionManager.Listener {
                override fun onPhaseChanged(phase: VoicePhase) {
                    _uiState.update { it.copy(voicePhase = phase) }
                }

                override fun onAudioLevelChanged(level: Float) {
                    _uiState.update { it.copy(voiceAudioLevel = level) }
                }

                override fun onTranscriptChanged(isUser: Boolean, text: String) {
                    _uiState.update {
                        if (isUser) {
                            it.copy(voiceLiveTranscript = text)
                        } else {
                            it.copy(voiceCaption = text)
                        }
                    }
                }

                override fun onTurnComplete(userText: String, assistantText: String) {
                    appendLiveVoiceTurn(userText, assistantText)
                }

                override fun onConnectionRestored() {
                    _uiState.update {
                        it.copy(voiceSessionError = null, voiceSessionWarning = null)
                    }
                }

                override fun onWarning(message: String) {
                    _uiState.update { it.copy(voiceSessionWarning = message) }
                }

                override fun onError(message: String, willRetry: Boolean) {
                    _uiState.update {
                        it.copy(
                            voiceSessionError = if (willRetry) null else message,
                            voiceSessionWarning = if (willRetry) message else null,
                            voicePhase = if (willRetry) VoicePhase.THINKING else VoicePhase.AUDIO_ERROR
                        )
                    }
                }
            }
        )
    }

    fun setLiveVoiceMuted(muted: Boolean) {
        liveSessionManager.setMuted(muted)
        _uiState.update {
            it.copy(voicePhase = if (muted) VoicePhase.MUTED else VoicePhase.LISTENING)
        }
    }

    fun interruptLiveVoice() {
        liveSessionManager.interrupt()
        _uiState.update { it.copy(voicePhase = VoicePhase.LISTENING) }
    }

    fun stopLiveVoice() {
        liveSessionManager.stop()
        _uiState.update {
            it.copy(
                voicePhase = VoicePhase.IDLE,
                voiceAudioLevel = 0f,
                voiceLiveTranscript = "",
                voiceCaption = "",
                voiceSessionError = null,
                voiceSessionWarning = null
            )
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

    fun onSendMessage(overridePrompt: String? = null) {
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

        val aiPlaceholderId = UUID.randomUUID().toString()
        val aiPlaceholder = ChatMessage(
            id = aiPlaceholderId,
            conversationId = convId,
            role = MessageRole.ASSISTANT,
            content = "",
            modelId = state.serverConfig.modelName.takeIf { state.serverConfig.isConfigured },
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
            startRealStream(
                messageId = aiPlaceholderId,
                config = state.serverConfig.copy(
                    systemPrompt = ensureSalihaPersona(state.serverConfig.systemPrompt)
                ),
                history = updatedMessages
            )
        } else {
            startSimulatedStream(
                messageId = aiPlaceholderId,
                fullText = SampleChatData.buildSimulatedResponse(prompt)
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
        val resetMessages = messages.mapIndexed { index, msg ->
            if (index == targetIndex) {
                msg.copy(
                    content = "",
                    modelId = state.serverConfig.modelName.takeIf { state.serverConfig.isConfigured },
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
            startRealStream(
                messageId = assistantMessage.id,
                config = state.serverConfig.copy(
                    systemPrompt = ensureSalihaPersona(state.serverConfig.systemPrompt)
                ),
                history = historyBefore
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

    private fun appendLiveVoiceTurn(userText: String, assistantText: String) {
        val cleanUser = userText.trim()
        val cleanAssistant = assistantText.trim()
        if (cleanUser.isEmpty() && cleanAssistant.isEmpty()) return

        val state = _uiState.value
        val now = System.currentTimeMillis()
        val conversationId = state.conversationId ?: UUID.randomUUID().toString()
        val title = state.conversationTitle.ifBlank {
            generateSmartTitle(cleanUser.ifBlank { cleanAssistant })
        }
        val additions = buildList {
            if (cleanUser.isNotEmpty()) {
                add(
                    ChatMessage(
                        id = UUID.randomUUID().toString(),
                        conversationId = conversationId,
                        role = MessageRole.USER,
                        content = cleanUser,
                        timestamp = now
                    )
                )
            }
            if (cleanAssistant.isNotEmpty()) {
                add(
                    ChatMessage(
                        id = UUID.randomUUID().toString(),
                        conversationId = conversationId,
                        role = MessageRole.ASSISTANT,
                        content = cleanAssistant,
                        modelId = "gemini-4-live",
                        timestamp = now + 1
                    )
                )
            }
        }
        _uiState.update {
            it.copy(
                conversationId = conversationId,
                conversationTitle = title,
                conversationCreatedAt = if (it.conversationCreatedAt > 0L) {
                    it.conversationCreatedAt
                } else {
                    now
                },
                messages = it.messages + additions,
                voiceLiveTranscript = "",
                voiceCaption = cleanAssistant
            )
        }
        persistCurrentConversation()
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

    private fun startRealStream(
        messageId: String,
        config: ServerConfig,
        history: List<ChatMessage>
    ) {
        streamingJob?.cancel()
        streamingJob = viewModelScope.launch {
            val builder = StringBuilder()

            networkRepository.streamChat(
                config = config,
                history = history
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
        fullText: String
    ) {
        streamingJob?.cancel()
        streamingJob = viewModelScope.launch {
            delay(800L)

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
                delay(28L)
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

    private fun formatErrorMessage(error: AppError): String = when (error) {
        AppError.NoConnection -> "Sunucuya bağlanılamadı. İnternet bağlantınızı ve sunucu adresini kontrol edin."
        AppError.Timeout -> "İstek zaman aşımına uğradı. Sunucu yoğun olabilir veya yanıt vermiyor."
        AppError.Unauthorized -> "Yetkilendirme başarısız (401). Sunucudaki API ayarlarını kontrol edin."
        AppError.RateLimited -> "Çok fazla istek gönderildi (429). Lütfen biraz bekleyip tekrar deneyin."
        is AppError.ServerError -> "Sunucu hatası oluştu (${error.code}). ${error.detail.orEmpty()}".trim()
        is AppError.HttpError -> "HTTP hatası (${error.code}). ${error.detail.orEmpty()}".trim()
        is AppError.InvalidConfiguration -> "Sunucu ayarı geçersiz: ${error.reason}"
        is AppError.Unknown -> error.detail ?: "Beklenmeyen bir hata oluştu."
    }

    override fun onCleared() {
        liveSessionManager.stop()
        super.onCleared()
    }
}
