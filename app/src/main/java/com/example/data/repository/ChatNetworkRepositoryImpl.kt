package com.example.data.repository

import com.example.data.local.preferences.SettingsDataStore
import com.example.data.remote.sse.AiStreamingClient
import com.example.data.remote.sse.StreamEvent
import com.example.domain.model.ChatMessage
import com.example.domain.model.ConnectionTestResult
import com.example.domain.model.ServerConfig
import com.example.domain.repository.ChatNetworkRepository
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * ChatNetworkRepository arayüzünün DataStore ve OkHttp SSE tabanlı gerçek implementasyonu.
 * Kullanıcının yerel veya özel sunucu ayarlarını kullanır.
 */
@Singleton
class ChatNetworkRepositoryImpl @Inject constructor(
    private val streamingClient: AiStreamingClient,
    private val settingsDataStore: SettingsDataStore
) : ChatNetworkRepository {

    override val serverConfig: Flow<ServerConfig> = settingsDataStore.serverConfigFlow

    override suspend fun saveServerConfig(config: ServerConfig) {
        settingsDataStore.saveServerConfig(config)
    }

    override fun streamChat(
        config: ServerConfig,
        history: List<ChatMessage>
    ): Flow<StreamEvent> = streamingClient.streamChat(config, history)

    override suspend fun testConnection(config: ServerConfig): ConnectionTestResult {
        return streamingClient.testConnection(config)
    }
}
