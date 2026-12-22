package com.example.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.domain.model.ApiFormat
import com.example.domain.model.AuthType
import com.example.domain.model.NvidiaModelRouter
import com.example.domain.model.ServerConfig
import com.example.domain.model.ThemeMode
import com.example.ui.theme.LumenTheme
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Hilt ViewModel ile bağlanan Ayarlar ekranı rotası.
 */
@Composable
fun SettingsRoute(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    SettingsScreen(
        uiState = uiState,
        onBack = onBack,
        onSaveServerConfig = viewModel::saveServerConfig,
        onTestConnection = viewModel::testConnection,
        onThemeModeChange = viewModel::setThemeMode,
        onFontScaleChange = viewModel::setFontScale,
        onLanguageChange = viewModel::setLanguageCode,
        onClearAllHistory = viewModel::clearAllHistory
    )
}

/**
 * Sunucu/model ayarları, şifreli API anahtarı, sistem istemi, sıcaklık,
 * tema, yazı boyutu, dil ve geçmiş temizleme ekranı.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onBack: () -> Unit,
    onSaveServerConfig: (ServerConfig, String, Boolean) -> Unit,
    onTestConnection: (ServerConfig) -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onFontScaleChange: (Float) -> Unit,
    onLanguageChange: (String) -> Unit,
    onClearAllHistory: () -> Unit
) {
    val lumenColors = LumenTheme.colors
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val savedMsg = stringResource(id = R.string.server_saved_toast)
    val saveErrorMsg = stringResource(id = R.string.settings_save_error)
    val clearedMsg = stringResource(id = R.string.settings_history_cleared)

    var baseUrl by remember { mutableStateOf(uiState.serverConfig.baseUrl) }
    var apiFormat by remember { mutableStateOf(uiState.serverConfig.apiFormat) }
    var customPath by remember { mutableStateOf(uiState.serverConfig.customEndpointPath) }
    var modelName by remember { mutableStateOf(uiState.serverConfig.modelName) }
    var autoModelSelection by remember { mutableStateOf(uiState.serverConfig.autoModelSelection) }
    var systemPrompt by remember { mutableStateOf(uiState.serverConfig.systemPrompt) }
    var nvidiaApiKey by remember { mutableStateOf("") }
    var removeNvidiaApiKey by remember { mutableStateOf(false) }
    var temperature by remember { mutableFloatStateOf(uiState.serverConfig.temperature) }
    var initializedFromStore by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.saveEventId) {
        if (uiState.saveEventId > 0) {
            if (uiState.saveSucceeded == true) {
                nvidiaApiKey = ""
                removeNvidiaApiKey = false
            }
            snackbarHostState.showSnackbar(
                if (uiState.saveSucceeded == true) savedMsg else saveErrorMsg
            )
        }
    }

    LaunchedEffect(uiState.isLoaded) {
        if (uiState.isLoaded && !initializedFromStore) {
            baseUrl = uiState.serverConfig.baseUrl
            apiFormat = uiState.serverConfig.apiFormat
            customPath = uiState.serverConfig.customEndpointPath
            modelName = uiState.serverConfig.modelName
            autoModelSelection = uiState.serverConfig.autoModelSelection
            systemPrompt = uiState.serverConfig.systemPrompt
            temperature = uiState.serverConfig.temperature
            initializedFromStore = true
        }
    }

    val isNvidia = baseUrl.contains("integrate.api.nvidia.com", ignoreCase = true)

    fun buildDraft(): ServerConfig {
        val trimmedUrl = baseUrl.trim()
        return ServerConfig(
            baseUrl = trimmedUrl,
            apiFormat = apiFormat,
            authType = if (trimmedUrl.contains("integrate.api.nvidia.com", ignoreCase = true)) {
                AuthType.BEARER_TOKEN
            } else {
                AuthType.NONE
            },
            customEndpointPath = customPath.trim(),
            modelName = modelName.trim(),
            autoModelSelection = autoModelSelection,
            systemPrompt = systemPrompt.trim(),
            temperature = temperature
        )
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .testTag("settings_screen_root"),
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("settings_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(id = R.string.settings_back)
                        )
                    }
                },
                title = {
                    Text(
                        text = stringResource(id = R.string.action_settings),
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                actions = {
                    TextButton(
                        onClick = {
                            onSaveServerConfig(buildDraft(), nvidiaApiKey, removeNvidiaApiKey)
                        },
                        enabled = !uiState.isSavingServerConfig,
                        modifier = Modifier.testTag("settings_save_button")
                    ) {
                        if (uiState.isSavingServerConfig) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                        } else {
                            Text(stringResource(id = R.string.action_save))
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                // 1. Sunucu & Model
                SettingsSectionCard(title = stringResource(id = R.string.settings_section_server)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SuggestionChip(
                            onClick = {
                                baseUrl = "https://integrate.api.nvidia.com"
                                apiFormat = ApiFormat.OPENAI_COMPATIBLE
                                modelName = NvidiaModelRouter.MODEL_FAST
                                autoModelSelection = true
                            },
                            label = { Text(stringResource(id = R.string.server_preset_nvidia)) }
                        )
                        SuggestionChip(
                            onClick = {
                                baseUrl = "http://10.0.2.2:11434"
                                apiFormat = ApiFormat.OLLAMA
                                modelName = "llama3.2"
                                autoModelSelection = false
                            },
                            label = { Text(stringResource(id = R.string.server_preset_ollama)) }
                        )
                        SuggestionChip(
                            onClick = {
                                baseUrl = "http://10.0.2.2:1234"
                                apiFormat = ApiFormat.OPENAI_COMPATIBLE
                                modelName = "local-model"
                                autoModelSelection = false
                            },
                            label = { Text(stringResource(id = R.string.server_preset_lmstudio)) }
                        )
                    }

                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = { baseUrl = it },
                        label = { Text(stringResource(id = R.string.server_base_url_label)) },
                        placeholder = { Text(stringResource(id = R.string.server_base_url_hint)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = apiFormat == ApiFormat.OPENAI_COMPATIBLE,
                            onClick = { apiFormat = ApiFormat.OPENAI_COMPATIBLE },
                            label = { Text(stringResource(id = R.string.server_format_openai), maxLines = 1) }
                        )
                        FilterChip(
                            selected = apiFormat == ApiFormat.OLLAMA,
                            onClick = { apiFormat = ApiFormat.OLLAMA },
                            label = { Text(stringResource(id = R.string.server_format_ollama), maxLines = 1) }
                        )
                        FilterChip(
                            selected = apiFormat == ApiFormat.CUSTOM,
                            onClick = { apiFormat = ApiFormat.CUSTOM },
                            label = { Text(stringResource(id = R.string.server_format_custom), maxLines = 1) }
                        )
                    }

                    AnimatedVisibility(visible = apiFormat == ApiFormat.CUSTOM) {
                        OutlinedTextField(
                            value = customPath,
                            onValueChange = { customPath = it },
                            label = { Text(stringResource(id = R.string.server_custom_endpoint_label)) },
                            placeholder = { Text(stringResource(id = R.string.server_custom_endpoint_hint)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    AnimatedVisibility(visible = isNvidia) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = stringResource(id = R.string.server_auto_model_title),
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = stringResource(id = R.string.server_auto_model_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = autoModelSelection,
                                    onCheckedChange = { autoModelSelection = it }
                                )
                            }
                            Text(
                                text = stringResource(id = R.string.server_nvidia_hint),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            OutlinedTextField(
                                value = nvidiaApiKey,
                                onValueChange = {
                                    nvidiaApiKey = it
                                    removeNvidiaApiKey = false
                                },
                                label = { Text(stringResource(id = R.string.settings_nvidia_api_key)) },
                                placeholder = { Text(stringResource(id = R.string.settings_nvidia_api_key_hint)) },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_nvidia_api_key")
                            )
                            Text(
                                text = stringResource(
                                    id = if (uiState.hasNvidiaApiKey && !removeNvidiaApiKey) {
                                        R.string.settings_api_key_saved
                                    } else {
                                        R.string.settings_api_key_help
                                    }
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (uiState.hasNvidiaApiKey && !removeNvidiaApiKey) {
                                TextButton(
                                    onClick = {
                                        nvidiaApiKey = ""
                                        removeNvidiaApiKey = true
                                    }
                                ) {
                                    Text(stringResource(id = R.string.settings_remove_api_key))
                                }
                            }
                            if (uiState.apiKeyStorageUnavailable) {
                                Text(
                                    text = stringResource(id = R.string.settings_api_key_storage_error),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = modelName,
                        onValueChange = {
                            modelName = it
                            if (isNvidia) autoModelSelection = false
                        },
                        enabled = !(isNvidia && autoModelSelection),
                        label = { Text(stringResource(id = R.string.server_model_label)) },
                        placeholder = { Text(stringResource(id = R.string.server_model_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    AnimatedVisibility(visible = isNvidia) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            NvidiaModelRouter.freeModels.forEach { preset ->
                                val categoryText = stringResource(id = preset.category.labelRes)
                                FilterChip(
                                    selected = !autoModelSelection && modelName == preset.modelId,
                                    onClick = {
                                        modelName = preset.modelId
                                        autoModelSelection = false
                                    },
                                    label = { Text("$categoryText · ${preset.shortName}", maxLines = 1) }
                                )
                            }
                        }
                    }

                    // Bağlantı testi sonucu
                    AnimatedVisibility(visible = uiState.connectionTestResult != null) {
                        uiState.connectionTestResult?.let { result ->
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = if (result.success) {
                                    lumenColors.success.copy(alpha = 0.14f)
                                } else {
                                    MaterialTheme.colorScheme.errorContainer
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (result.success) lumenColors.success.copy(alpha = 0.5f)
                                    else MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = if (result.success) Icons.Rounded.CheckCircle
                                        else Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = if (result.success) lumenColors.success
                                        else MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = result.message,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onTestConnection(buildDraft()) },
                            enabled = !uiState.isTestingConnection && baseUrl.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) {
                            if (uiState.isTestingConnection) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(id = R.string.server_testing), maxLines = 1)
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.NetworkCheck,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(id = R.string.action_test_connection), maxLines = 1)
                            }
                        }
                        Button(
                            onClick = {
                                onSaveServerConfig(buildDraft(), nvidiaApiKey, removeNvidiaApiKey)
                            },
                            enabled = !uiState.isSavingServerConfig,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (uiState.isSavingServerConfig) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                            } else {
                                Text(stringResource(id = R.string.action_save))
                            }
                        }
                    }
                }

                // 2. Model Davranışı (Sistem İstemi & Sıcaklık)
                SettingsSectionCard(title = stringResource(id = R.string.settings_section_behavior)) {
                    OutlinedTextField(
                        value = systemPrompt,
                        onValueChange = { systemPrompt = it },
                        label = { Text(stringResource(id = R.string.settings_system_prompt)) },
                        minLines = 2,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(id = R.string.settings_temperature),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = String.format(Locale.US, "%.1f", temperature),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = temperature,
                            onValueChange = { temperature = it },
                            valueRange = 0f..1.5f
                        )
                        Text(
                            text = stringResource(id = R.string.settings_temperature_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // 3. Görünüm & Dil
                SettingsSectionCard(title = stringResource(id = R.string.settings_section_appearance)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(id = R.string.theme_section_mode),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = uiState.themeMode == ThemeMode.DARK,
                                onClick = { onThemeModeChange(ThemeMode.DARK) },
                                label = { Text(stringResource(id = R.string.theme_dark)) }
                            )
                            FilterChip(
                                selected = uiState.themeMode == ThemeMode.LIGHT,
                                onClick = { onThemeModeChange(ThemeMode.LIGHT) },
                                label = { Text(stringResource(id = R.string.theme_light)) }
                            )
                            FilterChip(
                                selected = uiState.themeMode == ThemeMode.SYSTEM,
                                onClick = { onThemeModeChange(ThemeMode.SYSTEM) },
                                label = { Text(stringResource(id = R.string.theme_system)) }
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(id = R.string.theme_section_font_size),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = uiState.fontScale < 0.95f,
                                onClick = { onFontScaleChange(0.9f) },
                                label = { Text(stringResource(id = R.string.font_size_compact)) }
                            )
                            FilterChip(
                                selected = uiState.fontScale in 0.95f..1.05f,
                                onClick = { onFontScaleChange(1.0f) },
                                label = { Text(stringResource(id = R.string.font_size_normal)) }
                            )
                            FilterChip(
                                selected = uiState.fontScale > 1.05f,
                                onClick = { onFontScaleChange(1.15f) },
                                label = { Text(stringResource(id = R.string.font_size_large)) }
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(id = R.string.settings_language),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = uiState.languageCode == "system",
                                onClick = { onLanguageChange("system") },
                                label = { Text(stringResource(id = R.string.theme_system)) }
                            )
                            FilterChip(
                                selected = uiState.languageCode == "tr",
                                onClick = { onLanguageChange("tr") },
                                label = { Text(stringResource(id = R.string.settings_lang_tr)) }
                            )
                            FilterChip(
                                selected = uiState.languageCode == "en",
                                onClick = { onLanguageChange("en") },
                                label = { Text(stringResource(id = R.string.settings_lang_en)) }
                            )
                        }
                    }
                }

                // 4. Veri & Geçmiş
                SettingsSectionCard(title = stringResource(id = R.string.settings_section_data)) {
                    OutlinedButton(
                        onClick = { showClearDialog = true },
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_clear_history_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteSweep,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(id = R.string.settings_clear_history))
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text(stringResource(id = R.string.settings_clear_history)) },
            text = { Text(stringResource(id = R.string.settings_clear_history_confirm)) },
            confirmButton = {
                Button(
                    onClick = {
                        onClearAllHistory()
                        showClearDialog = false
                        scope.launch { snackbarHostState.showSnackbar(clearedMsg) }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(stringResource(id = R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text(stringResource(id = R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, LumenTheme.colors.dividerSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
            content()
        }
    }
}
