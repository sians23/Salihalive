package com.example.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.ApiFormat
import com.example.domain.model.AuthType
import com.example.domain.model.ConnectionTestResult
import com.example.domain.model.ServerConfig
import com.example.ui.theme.LumenTheme

/**
 * Sohbet ekranından hızlıca ücretsiz yerel sunucu (Ollama, LM Studio) veya
 * OpenAI uyumlu API bağlantısı yapılandırmaya ve test etmeye yarayan alt sayfa.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickServerSheet(
    initialConfig: ServerConfig,
    isTesting: Boolean,
    testResult: ConnectionTestResult?,
    onTestConnection: (ServerConfig) -> Unit,
    onSave: (ServerConfig) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val lumenColors = LumenTheme.colors

    var baseUrl by remember(initialConfig) {
        mutableStateOf(initialConfig.baseUrl)
    }
    var apiFormat by remember(initialConfig) {
        mutableStateOf(if (initialConfig.baseUrl.isBlank()) ApiFormat.OPENAI_COMPATIBLE else initialConfig.apiFormat)
    }
    var customPath by remember(initialConfig) { mutableStateOf(initialConfig.customEndpointPath) }
    var modelName by remember(initialConfig) {
        mutableStateOf(initialConfig.modelName.ifBlank { "local-model" })
    }

    fun currentDraft(): ServerConfig {
        val trimmedUrl = baseUrl.trim()
        return initialConfig.copy(
            baseUrl = trimmedUrl,
            apiFormat = apiFormat,
            authType = AuthType.NONE,
            customEndpointPath = customPath.trim(),
            modelName = modelName.trim()
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(id = R.string.server_sheet_title),
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = stringResource(id = R.string.server_sheet_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Hızlı ücretsiz sunucu hazır ayarları
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(id = R.string.server_presets_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SuggestionChip(
                        onClick = {
                            baseUrl = "http://10.0.2.2:11434"
                            apiFormat = ApiFormat.OLLAMA
                            modelName = "llama3.2"
                        },
                        label = { Text(stringResource(id = R.string.server_preset_ollama)) }
                    )
                    SuggestionChip(
                        onClick = {
                            baseUrl = "http://10.0.2.2:1234"
                            apiFormat = ApiFormat.OPENAI_COMPATIBLE
                            modelName = "local-model"
                        },
                        label = { Text(stringResource(id = R.string.server_preset_lmstudio)) }
                    )
                }
            }

            OutlinedTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it },
                label = { Text(stringResource(id = R.string.server_base_url_label)) },
                placeholder = { Text(stringResource(id = R.string.server_base_url_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("server_base_url_input")
            )

            // API Format seçici
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(id = R.string.server_api_format_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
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

            OutlinedTextField(
                value = modelName,
                onValueChange = { modelName = it },
                label = { Text(stringResource(id = R.string.server_model_label)) },
                placeholder = { Text(stringResource(id = R.string.server_model_hint)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("server_model_input")
            )

            // Bağlantı testi sonucu
            AnimatedVisibility(visible = testResult != null) {
                testResult?.let { result ->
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
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (result.success) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = if (result.success) lumenColors.success else MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = result.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            if (result.detectedModels.isNotEmpty()) {
                                Text(
                                    text = stringResource(id = R.string.server_detected_models),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    result.detectedModels.forEach { detected ->
                                        FilterChip(
                                            selected = modelName == detected,
                                            onClick = { modelName = detected },
                                            label = { Text(detected, maxLines = 1) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Test + Kaydet butonları
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { onTestConnection(currentDraft()) },
                    enabled = !isTesting && baseUrl.isNotBlank(),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("test_connection_button")
                ) {
                    if (isTesting) {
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
                    onClick = { onSave(currentDraft()) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("save_server_button")
                ) {
                    Text(stringResource(id = R.string.action_save))
                }
            }

            if (baseUrl.isNotBlank()) {
                TextButton(
                    onClick = {
                        baseUrl = ""
                        onSave(initialConfig.copy(baseUrl = "", authType = AuthType.NONE))
                    },
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Text(stringResource(id = R.string.server_clear_to_demo))
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
