package com.example.ui.settings

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.preferences.SettingsDataStore
import com.example.domain.model.ConnectionTestResult
import com.example.domain.model.ServerConfig
import com.example.domain.model.ThemeMode
import com.example.domain.repository.ChatHistoryRepository
import com.example.domain.repository.ChatNetworkRepository
import com.example.ui.voice.GeminiLiveSessionManager
import com.example.ui.voice.GeminiLiveVoices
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
    val liveBackendUrl: String = "",
    val liveVoiceName: String = GeminiLiveVoices.DEFAULT,
    val isTestingConnection: Boolean = false,
    val connectionTestResult: ConnectionTestResult? = null,
    val isPreviewingVoice: Boolean = false,
    val voicePreviewMessage: String? = null,
    val voicePreviewError: Boolean = false,
    val isSavingServerConfig: Boolean = false,
    val saveEventId: Int = 0,
    val saveSucceeded: Boolean? = null,
    val isLoaded: Boolean = false
)

/**
 * Sunucu ve Gemini Live ayarlarını, temayı, yazı boyutunu, dili ve sohbet geçmişini yönetir.
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsDataStore: SettingsDataStore,
    private val networkRepository: ChatNetworkRepository,
    private val historyRepository: ChatHistoryRepository,
    private val liveSessionManager: GeminiLiveSessionManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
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
                    languageCode = lang
                )
            }.collect { next ->
                _uiState.update { current ->
                    next.copy(
                        liveBackendUrl = current.liveBackendUrl,
                        liveVoiceName = current.liveVoiceName,
                        isTestingConnection = current.isTestingConnection,
                        connectionTestResult = current.connectionTestResult,
                        isPreviewingVoice = current.isPreviewingVoice,
                        voicePreviewMessage = current.voicePreviewMessage,
                        voicePreviewError = current.voicePreviewError,
                        isSavingServerConfig = current.isSavingServerConfig,
                        saveEventId = current.saveEventId,
                        saveSucceeded = current.saveSucceeded,
                        isLoaded = current.isLoaded
                    )
                }
            }
        }
        viewModelScope.launch {
            combine(
                settingsDataStore.liveBackendUrlFlow,
                settingsDataStore.liveVoiceNameFlow
            ) { url, voice -> url to voice }.collect { (url, voice) ->
                _uiState.update {
                    it.copy(liveBackendUrl = url, liveVoiceName = voice, isLoaded = true)
                }
            }
        }
    }

    fun saveServerConfig(config: ServerConfig) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingServerConfig = true, saveSucceeded = null) }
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
                    isSavingServerConfig = false,
                    saveEventId = it.saveEventId + 1,
                    saveSucceeded = true
                )
            }
        }
    }

    fun saveGeminiSettings(backendUrl: String, voiceName: String) {
        viewModelScope.launch {
            try {
                settingsDataStore.saveGeminiLiveSettings(backendUrl, voiceName)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (exception: Exception) {
                Log.e(TAG, "Could not save Gemini Live settings.", exception)
                _uiState.update {
                    it.copy(
                        voicePreviewMessage = "Sesli görüşme ayarları kaydedilemedi.",
                        voicePreviewError = true
                    )
                }
            }
        }
    }

    fun previewVoice(backendUrl: String, voiceName: String) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(isPreviewingVoice = true, voicePreviewMessage = null, voicePreviewError = false)
            }
            try {
                withContext(Dispatchers.IO) {
                    liveSessionManager.previewVoice(backendUrl, voiceName)
                }
                _uiState.update {
                    it.copy(
                        isPreviewingVoice = false,
                        voicePreviewMessage = "Ses örneği tamamlandı.",
                        voicePreviewError = false
                    )
                }
            } catch (cancellation: CancellationException) {
                _uiState.update { it.copy(isPreviewingVoice = false) }
                throw cancellation
            } catch (exception: Exception) {
                Log.e(TAG, "Gemini Live voice preview failed.", exception)
                _uiState.update {
                    it.copy(
                        isPreviewingVoice = false,
                        voicePreviewMessage = exception.message ?: "Ses örneği çalınamadı.",
                        voicePreviewError = true
                    )
                }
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

    private fun finishSave(success: Boolean) {
        _uiState.update {
            it.copy(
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
