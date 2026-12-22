package com.example.domain.repository

import com.example.data.remote.sse.StreamEvent
import com.example.domain.model.ChatMessage
import com.example.domain.model.ConnectionTestResult
import com.example.domain.model.ServerConfig
import kotlinx.coroutines.flow.Flow

/**
 * Yapay zeka sunucu iletişimi ve bağlantı testi için domain katmanı arayüzü.
 */
interface ChatNetworkRepository {
    val serverConfig: Flow<ServerConfig>
    suspend fun saveServerConfig(config: ServerConfig)
    fun streamChat(
        config: ServerConfig,
        history: List<ChatMessage>
    ): Flow<StreamEvent>
    suspend fun testConnection(config: ServerConfig): ConnectionTestResult
}
