package com.example.ui.settings

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.security.SecureKeyStore
import com.example.data.local.preferences.SettingsDataStore
import com.example.domain.model.ConnectionTestResult
import com.example.domain.model.ServerConfig
import com.example.domain.model.ThemeMode
import com.example.domain.repository.ChatHistoryRepository
import com.example.domain.repository.ChatNetworkRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Ayarlar ekranı arayüz durumu.
 */
data class SettingsUiState(
    val serverConfig: ServerConfig = ServerConfig(),
    val themeMode: ThemeMode = ThemeMode.DARK,
    val fontScale: Float = 1.0f,
    val languageCode: String = "system",
    val isTestingConnection: Boolean = false,
    val connectionTestResult: ConnectionTestResult? = null,
    val hasNvidiaApiKey: Boolean = false,
    val apiKeyStorageUnavailable: Boolean = false,
    val isSavingServerConfig: Boolean = false,
    val saveEventId: Int = 0,
    val saveSucceeded: Boolean? = null,
    val isLoaded: Boolean = false
)

/**
 * Sunucu/model yapılandırması, yerel API anahtarı, tema, yazı boyutu, dil ve geçmiş temizleme işlemlerini yönetir.
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsDataStore: SettingsDataStore,
    private val networkRepository: ChatNetworkRepository,
    private val historyRepository: ChatHistoryRepository,
    private val secureKeyStore: SecureKeyStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            try {
                val hasKey = withContext(Dispatchers.IO) { secureKeyStore.hasApiKey() }
                _uiState.update {
                    it.copy(hasNvidiaApiKey = hasKey, apiKeyStorageUnavailable = false)
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (e: Exception) {
                Log.e(TAG, "Could not read the encrypted API key.", e)
                _uiState.update { it.copy(apiKeyStorageUnavailable = true) }
            }
        }

        viewModelScope.launch {
            combine(
                settingsDataStore.serverConfigFlow,
                settingsDataStore.themeModeFlow,
                settingsDataStore.fontScaleFlow,
                settingsDataStore.languageCodeFlow
            ) { config, theme, fontScale, lang ->
                SettingsUiState(
                    serverConfig = config,
                    themeMode = theme,
                    fontScale = fontScale,
                    languageCode = lang,
                    isTestingConnection = _uiState.value.isTestingConnection,
                    connectionTestResult = _uiState.value.connectionTestResult,
                    isLoaded = true
                )
            }.collect { next ->
                _uiState.update {
                    next.copy(
                        hasNvidiaApiKey = it.hasNvidiaApiKey,
                        apiKeyStorageUnavailable = it.apiKeyStorageUnavailable,
                        isSavingServerConfig = it.isSavingServerConfig,
                        saveEventId = it.saveEventId,
                        saveSucceeded = it.saveSucceeded
                    )
                }
            }
        }
    }

    fun saveServerConfig(config: ServerConfig, apiKey: String, removeApiKey: Boolean) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingServerConfig = true, saveSucceeded = null) }
            val keyChanged = apiKey.isNotBlank() || removeApiKey
            if (keyChanged) {
                try {
                    withContext(Dispatchers.IO) {
                        if (apiKey.isNotBlank()) {
                            secureKeyStore.saveApiKey(apiKey)
                        } else {
                            secureKeyStore.clearApiKey()
                        }
                    }
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (e: Exception) {
                    Log.e(TAG, "Could not save the encrypted API key.", e)
                    finishSave(success = false, storageError = true)
                    return@launch
                }
                _uiState.update {
                    it.copy(
                        hasNvidiaApiKey = apiKey.isNotBlank(),
                        apiKeyStorageUnavailable = false
                    )
                }
            }

            try {
                networkRepository.saveServerConfig(config)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (e: Exception) {
                Log.e(TAG, "Could not save server configuration.", e)
                finishSave(success = false)
                return@launch
            }
            _uiState.update {
                it.copy(
                    hasNvidiaApiKey = when {
                        keyChanged -> apiKey.isNotBlank()
                        else -> it.hasNvidiaApiKey
                    },
                    apiKeyStorageUnavailable = if (keyChanged) false else it.apiKeyStorageUnavailable,
                    isSavingServerConfig = false,
                    saveEventId = it.saveEventId + 1,
                    saveSucceeded = true
                )
            }
        }
    }

    fun testConnection(config: ServerConfig) {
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

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            settingsDataStore.saveThemeMode(mode)
        }
    }

    fun setFontScale(scale: Float) {
        viewModelScope.launch {
            settingsDataStore.saveFontScale(scale)
        }
    }

    fun setLanguageCode(code: String) {
        viewModelScope.launch {
            settingsDataStore.saveLanguageCode(code)
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            historyRepository.clearAll()
        }
    }

    private fun finishSave(success: Boolean, storageError: Boolean? = null) {
        _uiState.update {
            it.copy(
                apiKeyStorageUnavailable = storageError ?: it.apiKeyStorageUnavailable,
                isSavingServerConfig = false,
                saveEventId = it.saveEventId + 1,
                saveSucceeded = success
            )
        }
    }

    private companion object {
        const val TAG = "SettingsViewModel"
    }
}
