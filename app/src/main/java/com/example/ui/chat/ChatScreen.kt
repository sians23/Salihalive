package com.example.ui.chat

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.domain.model.ChatMessage
import com.example.domain.model.MessageRole
import com.example.domain.model.ServerConfig
import com.example.domain.model.ThemeMode
import com.example.ui.theme.ChatShapes
import com.example.ui.theme.LumenTheme
import com.example.ui.voice.VoiceChatOverlay
import com.example.ui.voice.VoicePhase
import com.example.ui.voice.VoiceSessionManager
import com.example.ui.voice.extractReadySpeechSentences
import com.example.ui.voice.naturalThinkingFillers
import com.example.ui.voice.stripMarkdownForSpeech
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Hilt ViewModel ile bağlanan ana sohbet ekranı.
 */
@Composable
fun ChatRoute(
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onOpenSettings: () -> Unit = {},
    viewModel: ChatViewModel = hiltViewModel(),
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    ChatScreen(
        uiState = uiState,
        isDarkTheme = isDarkTheme,
        onToggleTheme = onToggleTheme,
        onOpenSettings = onOpenSettings,
        onInputChange = viewModel::onInputChange,
        onSendClick = { viewModel.onSendMessage() },
        onSuggestionClick = { prompt -> viewModel.onSendMessage(overridePrompt = prompt) },
        onVoicePrompt = { prompt -> viewModel.onSendMessage(overridePrompt = prompt, isVoiceMode = true) },
        onStopClick = viewModel::stopGeneration,
        onNewChatClick = viewModel::onNewChat,
        onLoadDemoClick = viewModel::onLoadDemoChat,
        onAttachImage = viewModel::onAttachImage,
        onRemoveImage = viewModel::onRemoveImage,
        onEditMessage = viewModel::onStartEdit,
        onCancelEdit = viewModel::onCancelEdit,
        onRegenerateMessage = viewModel::onRegenerate,
        onRetryMessage = viewModel::onRetry,
        onSelectConversation = viewModel::openConversation,
        onHistorySearchChange = viewModel::onHistorySearchChange,
        onRenameConversation = viewModel::renameConversation,
        onDeleteConversation = viewModel::deleteConversation,
        onTestServerConnection = viewModel::testServerConnection,
        onSaveServerConfig = viewModel::saveServerConfig,
        onClearConnectionTest = viewModel::clearConnectionTestResult,
        modifier = modifier
    )
}

/**
 * Durumdan bağımsız (stateless) sohbet ekranı arayüzü.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    uiState: ChatUiState,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onInputChange: (String) -> Unit,
    onSendClick: () -> Unit,
    onSuggestionClick: (String) -> Unit,
    onVoicePrompt: (String) -> Unit = onSuggestionClick,
    onStopClick: () -> Unit,
    onNewChatClick: () -> Unit,
    onLoadDemoClick: () -> Unit,
    onAttachImage: (String) -> Unit,
    onRemoveImage: () -> Unit,
    onEditMessage: (ChatMessage) -> Unit,
    onCancelEdit: () -> Unit,
    onRegenerateMessage: (ChatMessage) -> Unit,
    onRetryMessage: (ChatMessage) -> Unit,
    onSelectConversation: (String) -> Unit = {},
    onHistorySearchChange: (String) -> Unit = {},
    onRenameConversation: (String, String) -> Unit = { _, _ -> },
    onDeleteConversation: (String) -> Unit = {},
    onTestServerConnection: (ServerConfig) -> Unit = {},
    onSaveServerConfig: (ServerConfig) -> Unit = {},
    onClearConnectionTest: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val snackbarHostState = remember { SnackbarHostState() }

    val copiedText = stringResource(id = R.string.chat_copied)
    val shareChooserTitle = stringResource(id = R.string.chat_share_chooser)
    val codeSpokenPlaceholder = stringResource(id = R.string.voice_code_spoken_placeholder)
    val serverSavedText = stringResource(id = R.string.server_saved_toast)
    val liveDisclaimerText = stringResource(id = R.string.server_live_disclaimer)
    val demoDisclaimerText = stringResource(id = R.string.chat_disclaimer)

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    var showServerSheet by remember { mutableStateOf(false) }

    // Saliha Live (NVIDIA metin yanıtı + Android konuşma tanıma/TTS) durumu
    var isVoiceOpen by remember { mutableStateOf(false) }
    var voicePhase by remember { mutableStateOf(VoicePhase.IDLE) }
    var isVoiceMuted by remember { mutableStateOf(false) }
    var voiceAudioLevel by remember { mutableFloatStateOf(0f) }
    var voiceLiveTranscript by remember { mutableStateOf("") }
    var voiceCaption by remember { mutableStateOf("") }
    var voiceReplyText by remember { mutableStateOf("") }
    var waitingForVoiceReply by remember { mutableStateOf(false) }
    var voiceActiveReplyId by remember { mutableStateOf<String?>(null) }
    var voiceSpokenCursor by remember { mutableStateOf(0) }
    var voiceFillerIndex by remember { mutableStateOf(0) }

    val latestVoiceOpen by rememberUpdatedState(isVoiceOpen)
    val latestVoiceMuted by rememberUpdatedState(isVoiceMuted)
    val latestVoicePrompt by rememberUpdatedState(onVoicePrompt)

    val voiceContext = remember(context) { context.applicationContext ?: context }
    val voiceManager = remember(voiceContext) {
        VoiceSessionManager(
            context = voiceContext,
            onRmsChanged = { level -> voiceAudioLevel = level },
            onPartialTranscript = { partial -> voiceLiveTranscript = partial },
            onFinalTranscript = { finalText ->
                voiceLiveTranscript = finalText
                voiceCaption = finalText
                voiceReplyText = ""
                voiceActiveReplyId = null
                voiceSpokenCursor = 0
                waitingForVoiceReply = true
                voicePhase = VoicePhase.THINKING
                latestVoicePrompt(finalText)
            },
            onListeningStateChanged = { listening ->
                if (listening && latestVoiceOpen && !latestVoiceMuted && !waitingForVoiceReply) {
                    voicePhase = VoicePhase.LISTENING
                }
            },
            onSpeakingStarted = {
                if (latestVoiceOpen && !latestVoiceMuted) {
                    voicePhase = VoicePhase.SPEAKING
                }
            },
            onSpeakingFinished = {
                if (latestVoiceOpen && !latestVoiceMuted) {
                    waitingForVoiceReply = false
                    voiceActiveReplyId = null
                    voiceSpokenCursor = 0
                    voiceLiveTranscript = ""
                    voicePhase = VoicePhase.LISTENING
                }
            },
            onUnavailable = {
                voicePhase = VoicePhase.UNAVAILABLE
            },
            onSoftError = {
                voiceLiveTranscript = ""
            },
            onSpeechOutputError = {
                if (latestVoiceOpen && !latestVoiceMuted) {
                    voicePhase = VoicePhase.AUDIO_ERROR
                }
            }
        )
    }

    DisposableEffect(voiceManager) {
        onDispose { voiceManager.release() }
    }

    LaunchedEffect(isVoiceOpen, voicePhase, isVoiceMuted) {
        if (!isVoiceOpen) {
            voiceManager.stopListening()
            voiceManager.stopSpeaking()
        } else if (isVoiceMuted) {
            voiceManager.stopListening()
        } else if (voicePhase == VoicePhase.LISTENING) {
            voiceManager.startListening()
        }
    }

    LaunchedEffect(isVoiceOpen, waitingForVoiceReply, uiState.isThinking) {
        if (isVoiceOpen && waitingForVoiceReply && uiState.isThinking) {
            voiceManager.warmUp()
            delay(380L)
            val hasStartedReply = uiState.messages
                .lastOrNull { it.role == MessageRole.ASSISTANT }
                ?.content
                ?.isNotBlank() == true
            if (isVoiceOpen && waitingForVoiceReply && uiState.isThinking && !hasStartedReply && !isVoiceMuted) {
                val filler = naturalThinkingFillers[voiceFillerIndex % naturalThinkingFillers.size]
                voiceFillerIndex++
                voiceCaption = filler
                voiceManager.speakFiller(filler)
            }
        }
    }

    val latestAssistantForVoice = uiState.messages.lastOrNull { it.role == MessageRole.ASSISTANT }
    LaunchedEffect(
        isVoiceOpen,
        waitingForVoiceReply,
        uiState.isThinking,
        uiState.isGenerating,
        latestAssistantForVoice?.id,
        latestAssistantForVoice?.content
    ) {
        if (!isVoiceOpen || !waitingForVoiceReply) return@LaunchedEffect
        val assistant = latestAssistantForVoice ?: return@LaunchedEffect

        if (voiceActiveReplyId != assistant.id) {
            voiceActiveReplyId = assistant.id
            voiceSpokenCursor = 0
            voiceManager.beginReplyTurn()
        }

        val streamDone = !uiState.isThinking && !uiState.isGenerating
        if (assistant.content.isNotBlank()) {
            voiceReplyText = assistant.content
            voiceCaption = assistant.content
            val (readySentences, newCursor) = extractReadySpeechSentences(
                rawText = assistant.content,
                alreadyConsumed = voiceSpokenCursor,
                flushRemainder = streamDone,
                codePlaceholder = codeSpokenPlaceholder
            )
            if (readySentences.isNotEmpty()) {
                voiceSpokenCursor = newCursor
                readySentences.forEach { sentence ->
                    voiceManager.enqueueSentence(sentence)
                }
            }
        }

        if (streamDone && (assistant.content.isNotBlank() || !uiState.isThinking)) {
            voiceManager.markReplyStreamComplete()
        }
    }

    BackHandler(enabled = isVoiceOpen) {
        isVoiceOpen = false
        waitingForVoiceReply = false
        voicePhase = VoicePhase.IDLE
        voiceLiveTranscript = ""
        voiceCaption = ""
        voiceReplyText = ""
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        isVoiceOpen = true
        isVoiceMuted = false
        voiceLiveTranscript = ""
        voiceCaption = ""
        voiceReplyText = ""
        voicePhase = if (granted) VoicePhase.LISTENING else VoicePhase.PERMISSION_DENIED
    }

    val openVoiceMode: () -> Unit = {
        val hasPermission = runCatching {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (hasPermission) {
            isVoiceOpen = true
            isVoiceMuted = false
            voiceLiveTranscript = ""
            voiceCaption = ""
            voiceReplyText = ""
            voicePhase = VoicePhase.LISTENING
        } else {
            runCatching {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }.onFailure {
                isVoiceOpen = true
                voicePhase = VoicePhase.UNAVAILABLE
            }
        }
    }

    // İzin gerektirmeyen sistem Fotoğraf Seçici (Google Play uyumlu)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onAttachImage(uri.toString())
        }
    }

    // Kullanıcı yukarı kaydırdığında "Aşağı git" yüzen butonunu göster
    val showScrollToBottom by remember {
        derivedStateOf {
            uiState.messages.isNotEmpty() && listState.canScrollForward
        }
    }

    val lastMessageLength = uiState.messages.lastOrNull()?.content?.length ?: 0

    // Yeni mesaj eklendiğinde veya streaming sırasında en alta otomatik kaydır
    LaunchedEffect(uiState.messages.size, lastMessageLength) {
        if (uiState.messages.isNotEmpty()) {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val nearBottom = lastVisible >= (uiState.messages.lastIndex - 2)
            if (nearBottom || uiState.isThinking) {
                listState.animateScrollToItem(uiState.messages.lastIndex)
            }
        }
    }

    BackHandler(enabled = drawerState.isOpen && !isVoiceOpen) {
        scope.launch { drawerState.close() }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = !isVoiceOpen,
        drawerContent = {
            HistoryDrawerContent(
                conversations = uiState.conversations,
                activeConversationId = uiState.conversationId,
                searchQuery = uiState.historySearchQuery,
                isLoading = uiState.isLoadingHistory,
                onSearchQueryChange = onHistorySearchChange,
                onNewChatClick = {
                    scope.launch { drawerState.close() }
                    onNewChatClick()
                },
                onSelectConversation = { id ->
                    scope.launch { drawerState.close() }
                    onSelectConversation(id)
                },
                onRenameConversation = onRenameConversation,
                onDeleteConversation = onDeleteConversation,
                onOpenSettingsClick = {
                    scope.launch {
                        drawerState.close()
                        onOpenSettings()
                    }
                }
            )
        }
    ) {
    Box(modifier = modifier.fillMaxSize()) {
    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .testTag("chat_screen_root"),
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    IconButton(
                        onClick = { scope.launch { drawerState.open() } },
                        modifier = Modifier.testTag("chat_menu_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Menu,
                            contentDescription = stringResource(id = R.string.chat_open_menu)
                        )
                    }
                },
                title = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = uiState.conversationTitle.ifBlank {
                                stringResource(id = R.string.chat_default_title)
                            },
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Surface(
                            shape = ChatShapes.Pill,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (uiState.isLiveServer) {
                                    LumenTheme.colors.success.copy(alpha = 0.55f)
                                } else {
                                    LumenTheme.colors.dividerSubtle
                                }
                            ),
                            modifier = Modifier
                                .clip(ChatShapes.Pill)
                                .clickable {
                                    onClearConnectionTest()
                                    showServerSheet = true
                                }
                                .testTag("model_server_badge")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (uiState.isLiveServer) LumenTheme.colors.success
                                            else LumenTheme.colors.warning
                                        )
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(
                                        id = if (uiState.isLiveServer) R.string.server_badge_online
                                        else R.string.server_badge_demo
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = onToggleTheme,
                        modifier = Modifier.testTag("chat_theme_toggle")
                    ) {
                        Icon(
                            imageVector = if (isDarkTheme) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                            contentDescription = stringResource(id = R.string.chat_toggle_theme)
                        )
                    }
                    IconButton(
                        onClick = onNewChatClick,
                        modifier = Modifier.testTag("chat_new_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AddComment,
                            contentDescription = stringResource(id = R.string.action_new_chat)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
            ) {
                if (uiState.messages.isEmpty()) {
                    ChatEmptyState(
                        suggestions = SampleChatData.suggestions,
                        onSuggestionClick = onSuggestionClick,
                        onLoadDemoClick = onLoadDemoClick,
                        modifier = Modifier.align(Alignment.Center)
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 12.dp,
                            bottom = 24.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("chat_messages_list")
                    ) {
                        itemsIndexed(
                            items = uiState.messages,
                            key = { _, msg -> msg.id }
                        ) { index, message ->
                            val isThinkingPlaceholder =
                                uiState.isThinking &&
                                    index == uiState.messages.lastIndex &&
                                    message.content.isEmpty()

                            ChatMessageItem(
                                message = message,
                                isThinkingPlaceholder = isThinkingPlaceholder,
                                onCopy = { text ->
                                    clipboard.setText(AnnotatedString(text))
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch { snackbarHostState.showSnackbar(copiedText) }
                                },
                                onShare = { text ->
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, text)
                                    }
                                    val chooser = Intent.createChooser(shareIntent, shareChooserTitle).apply {
                                        if (context !is android.app.Activity) {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                    }
                                    runCatching { context.startActivity(chooser) }
                                },
                                onRegenerate = onRegenerateMessage,
                                onEdit = onEditMessage,
                                onRetry = onRetryMessage
                            )
                        }
                    }
                }

                // Yüzen "Aşağı git" butonu
                androidx.compose.animation.AnimatedVisibility(
                    visible = showScrollToBottom,
                    enter = fadeIn() + scaleIn(initialScale = 0.8f),
                    exit = fadeOut() + scaleOut(targetScale = 0.8f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 10.dp)
                ) {
                    SmallFloatingActionButton(
                        onClick = {
                            scope.launch {
                                if (uiState.messages.isNotEmpty()) {
                                    listState.animateScrollToItem(uiState.messages.lastIndex)
                                }
                            }
                        },
                        shape = CircleShape,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("scroll_to_bottom_fab")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = stringResource(id = R.string.chat_scroll_to_bottom)
                        )
                    }
                }
            }

            // Alt mesaj giriş kutusu
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
                    .navigationBarsPadding()
            ) {
                ChatComposer(
                    inputText = uiState.inputText,
                    attachedImageUri = uiState.attachedImageUri,
                    isGenerating = uiState.isGenerating || uiState.isThinking,
                    isEditing = uiState.editingMessageId != null,
                    onInputChange = onInputChange,
                    onSendClick = onSendClick,
                    onStopClick = onStopClick,
                    onAttachClick = {
                        runCatching {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                    },
                    onRemoveAttachment = onRemoveImage,
                    onMicClick = openVoiceMode,
                    onCancelEdit = onCancelEdit,
                    disclaimerText = if (uiState.isLiveServer) liveDisclaimerText else demoDisclaimerText
                )
            }
        }
    }

    if (showServerSheet) {
        QuickServerSheet(
            initialConfig = uiState.serverConfig,
            isTesting = uiState.isTestingConnection,
            testResult = uiState.connectionTestResult,
            onTestConnection = onTestServerConnection,
            onSave = { config ->
                onSaveServerConfig(config)
                showServerSheet = false
                scope.launch { snackbarHostState.showSnackbar(serverSavedText) }
            },
            onDismiss = {
                showServerSheet = false
                onClearConnectionTest()
            }
        )
    }

    VoiceChatOverlay(
        visible = isVoiceOpen,
        phase = voicePhase,
        audioLevel = voiceAudioLevel,
        isMuted = isVoiceMuted,
        liveTranscript = voiceLiveTranscript,
        captionText = voiceCaption,
        isDemoMode = !uiState.isLiveServer,
        canRetrySpeech = voiceReplyText.isNotBlank() && !uiState.isThinking && !uiState.isGenerating,
        canResumeListening = !waitingForVoiceReply || (!uiState.isThinking && !uiState.isGenerating),
        onToggleMute = {
            isVoiceMuted = !isVoiceMuted
            if (isVoiceMuted) {
                voiceManager.stopListening()
                voiceManager.stopSpeaking()
                voicePhase = VoicePhase.MUTED
            } else {
                voiceLiveTranscript = ""
                voicePhase = VoicePhase.LISTENING
            }
        },
        onInterruptClick = {
            voiceManager.stopSpeaking()
            onStopClick()
            waitingForVoiceReply = false
            voiceActiveReplyId = null
            voiceSpokenCursor = 0
            isVoiceMuted = false
            voiceLiveTranscript = ""
            voicePhase = VoicePhase.LISTENING
        },
        onRetrySpeechOutput = {
            val retryText = stripMarkdownForSpeech(voiceReplyText, codeSpokenPlaceholder)
            if (retryText.isNotBlank() && !uiState.isThinking && !uiState.isGenerating) {
                voicePhase = VoicePhase.THINKING
                voiceManager.retrySpeech(retryText)
            } else if (!uiState.isThinking && !uiState.isGenerating) {
                voicePhase = VoicePhase.LISTENING
                voiceManager.startListening()
            }
        },
        onRequestPermission = {
            runCatching {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }.onFailure {
                voicePhase = VoicePhase.UNAVAILABLE
            }
        },
        onClose = {
            isVoiceOpen = false
            waitingForVoiceReply = false
            voiceActiveReplyId = null
            voiceSpokenCursor = 0
            voicePhase = VoicePhase.IDLE
            voiceLiveTranscript = ""
            voiceCaption = ""
            voiceReplyText = ""
        }
    )
    }
    }
}

@Preview(showBackground = true, name = "Chat Empty - Dark")
@Composable
private fun ChatEmptyDarkPreview() {
    LumenTheme(themeMode = ThemeMode.DARK) {
        ChatScreen(
            uiState = ChatUiState(),
            isDarkTheme = true,
            onToggleTheme = {},
            onInputChange = {},
            onSendClick = {},
            onSuggestionClick = {},
            onStopClick = {},
            onNewChatClick = {},
            onLoadDemoClick = {},
            onAttachImage = {},
            onRemoveImage = {},
            onEditMessage = {},
            onCancelEdit = {},
            onRegenerateMessage = {},
            onRetryMessage = {}
        )
    }
}

@Preview(
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_NO,
    name = "Chat Demo - Light"
)
@Composable
private fun ChatDemoLightPreview() {
    LumenTheme(themeMode = ThemeMode.LIGHT) {
        ChatScreen(
            uiState = ChatUiState(
                conversationTitle = SampleChatData.demoConversationTitle,
                messages = SampleChatData.demoMessages
            ),
            isDarkTheme = false,
            onToggleTheme = {},
            onInputChange = {},
            onSendClick = {},
            onSuggestionClick = {},
            onStopClick = {},
            onNewChatClick = {},
            onLoadDemoClick = {},
            onAttachImage = {},
            onRemoveImage = {},
            onEditMessage = {},
            onCancelEdit = {},
            onRegenerateMessage = {},
            onRetryMessage = {}
        )
    }
}
