package com.example.data.repository

import com.example.core.common.AppError
import com.example.core.security.SecureKeyStore
import com.example.data.local.preferences.SettingsDataStore
import com.example.data.remote.sse.AiStreamingClient
import com.example.data.remote.sse.StreamEvent
import com.example.di.IoDispatcher
import com.example.domain.model.ChatMessage
import com.example.domain.model.ConnectionTestResult
import com.example.domain.model.ServerConfig
import com.example.domain.repository.ChatNetworkRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * ChatNetworkRepository arayüzünün DataStore ve OkHttp SSE tabanlı gerçek implementasyonu.
 * NVIDIA NIM anahtarı Android Keystore ile şifrelenmiş kullanıcı ayarlarından alınır.
 */
@Singleton
class ChatNetworkRepositoryImpl @Inject constructor(
    private val streamingClient: AiStreamingClient,
    private val settingsDataStore: SettingsDataStore,
    private val secureKeyStore: SecureKeyStore,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : ChatNetworkRepository {

    override val serverConfig: Flow<ServerConfig> = settingsDataStore.serverConfigFlow

    private fun resolveApiKey(config: ServerConfig): String {
        if (!config.isNvidiaEndpoint()) {
            return ""
        }
        return secureKeyStore.getApiKey()
    }

    override suspend fun saveServerConfig(config: ServerConfig) {
        settingsDataStore.saveServerConfig(config)
    }

    override fun streamChat(
        config: ServerConfig,
        history: List<ChatMessage>,
        maxTokens: Int?,
        disableThinking: Boolean
    ): Flow<StreamEvent> = flow {
        val apiKey = try {
            withContext(ioDispatcher) { resolveApiKey(config) }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            emit(
                StreamEvent.Failure(
                    AppError.Unknown("API anahtarı güvenli depodan okunamadı. Ayarları kontrol edin.")
                )
            )
            return@flow
        }
        emitAll(
            streamingClient.streamChat(
                config = config,
                apiKey = apiKey,
                history = history,
                maxTokens = maxTokens,
                disableThinking = disableThinking
            )
        )
    }

    override suspend fun testConnection(config: ServerConfig): ConnectionTestResult {
        val apiKey = try {
            withContext(ioDispatcher) { resolveApiKey(config) }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            return ConnectionTestResult(
                success = false,
                message = "API anahtarı güvenli depodan okunamadı. Ayarları kontrol edin."
            )
        }
        return streamingClient.testConnection(config, apiKey)
    }
}
