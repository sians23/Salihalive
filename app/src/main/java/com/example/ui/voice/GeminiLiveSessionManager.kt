package com.example.ui.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.util.Base64
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.di.IoDispatcher
import com.example.domain.model.ChatMessage
import com.example.domain.model.MessageRole
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GeminiLiveSessionManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val httpClient: OkHttpClient,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {
    interface Listener {
        fun onPhaseChanged(phase: VoicePhase)
        fun onAudioLevelChanged(level: Float) = Unit
        fun onTranscriptChanged(isUser: Boolean, text: String) = Unit
        fun onTurnComplete(userText: String, assistantText: String) = Unit
        fun onConnectionRestored() = Unit
        fun onWarning(message: String) = Unit
        fun onError(message: String, willRetry: Boolean) = Unit
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val audioWriter = Executors.newSingleThreadExecutor()
    private val playbackGeneration = AtomicInteger()
    private val writtenFrames = AtomicLong()
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val stateLock = Any()

    @Volatile private var active = false
    @Volatile private var muted = false
    @Volatile private var suppressPlayback = false
    @Volatile private var isPreview = false
    @Volatile private var reconnectScheduled = false
    @Volatile private var waitingForPlaybackDrain = false
    @Volatile private var turnProducedAudio = false

    @Volatile private var sessionGeneration = 0
    @Volatile private var connectionAttempt = 0
    private var reconnectCount = 0
    @Volatile private var backendUrl = ""
    @Volatile private var voiceName = GeminiLiveVoices.DEFAULT
    @Volatile private var previewPrompt: String? = null
    @Volatile private var listener: Listener? = null
    @Volatile private var previewResult: CompletableDeferred<Unit>? = null
    @Volatile private var socket: WebSocket? = null
    @Volatile private var audioRecord: AudioRecord? = null
    @Volatile private var audioTrack: AudioTrack? = null
    @Volatile private var echoCanceler: AcousticEchoCanceler? = null
    @Volatile private var captureThread: Thread? = null
    private var reconnectJob: Job? = null
    private val inputTranscript = StringBuilder()
    private val outputTranscript = StringBuilder()
    private val conversationHistory = mutableListOf<ContextMessage>()

    fun start(
        backendUrl: String,
        voiceName: String,
        history: List<ChatMessage>,
        listener: Listener
    ) {
        begin(
            backendUrl,
            voiceName,
            history,
            listener,
            preview = false,
            previewText = null,
            result = null
        )
    }

    suspend fun previewVoice(backendUrl: String, voiceName: String) {
        val result = CompletableDeferred<Unit>()
        begin(
            backendUrl = backendUrl,
            voiceName = voiceName,
            history = emptyList(),
            listener = object : Listener {
                override fun onPhaseChanged(phase: VoicePhase) = Unit

                override fun onError(message: String, willRetry: Boolean) {
                    if (!willRetry) result.completeExceptionally(IOException(message))
                }
            },
            preview = true,
            previewText = "Merhaba! Ben seçtiğin sesim. Seninle tanıştığıma sevindim.",
            result = result
        )
        try {
            withTimeout(PREVIEW_TIMEOUT_MS) { result.await() }
        } catch (timeout: TimeoutCancellationException) {
            throw IOException("Ses örneği zaman aşımına uğradı.", timeout)
        } finally {
            stop()
        }
    }

    fun setMuted(value: Boolean) {
        muted = value
        if (active) {
            listener?.onPhaseChanged(if (value) VoicePhase.MUTED else VoicePhase.LISTENING)
        }
    }

    fun interrupt() {
        if (!active) return
        suppressPlayback = true
        flushPlayback()
        listener?.onPhaseChanged(VoicePhase.LISTENING)
    }

    fun stop() {
        synchronized(stateLock) {
            active = false
            sessionGeneration += 1
            reconnectJob?.cancel()
            reconnectJob = null
            reconnectScheduled = false
            socket?.close(1000, "Session closed")
            socket = null
            previewResult?.completeExceptionally(IOException("Ses örneği durduruldu."))
            previewResult = null
            inputTranscript.setLength(0)
            outputTranscript.setLength(0)
            conversationHistory.clear()
        }
        releaseAudioResources()
        listener?.onPhaseChanged(VoicePhase.IDLE)
        listener = null
        muted = false
        suppressPlayback = false
        waitingForPlaybackDrain = false
        turnProducedAudio = false
    }

    private fun begin(
        backendUrl: String,
        voiceName: String,
        history: List<ChatMessage>,
        listener: Listener,
        preview: Boolean,
        previewText: String?,
        result: CompletableDeferred<Unit>?
    ) {
        stop()
        val cleanUrl = backendUrl.trim().trimEnd('/')
        if (cleanUrl.isBlank()) {
            listener.onPhaseChanged(VoicePhase.AUDIO_ERROR)
            listener.onError("Sesli görüşme sunucusu ayarlı değil. Ayarlar'dan sunucu adresini girin.", false)
            result?.completeExceptionally(IOException("Sesli görüşme sunucusu ayarlı değil."))
            return
        }
        if (voiceName !in GeminiLiveVoices.names) {
            listener.onPhaseChanged(VoicePhase.AUDIO_ERROR)
            listener.onError("Seçilen ses desteklenmiyor. Ayarlardan kullanılabilir bir ses seçin.", false)
            result?.completeExceptionally(IOException("Seçilen ses desteklenmiyor."))
            return
        }

        synchronized(stateLock) {
            sessionGeneration += 1
            active = true
            muted = false
            suppressPlayback = false
            isPreview = preview
            reconnectCount = 0
            this.backendUrl = cleanUrl
            this.voiceName = voiceName
            this.previewPrompt = previewText
            conversationHistory.clear()
            if (!preview) {
                conversationHistory.addAll(
                    history
                        .filter { it.content.isNotBlank() && !it.isError }
                        .takeLast(MAX_HISTORY_MESSAGES)
                        .mapNotNull { message ->
                            val role = when (message.role) {
                                MessageRole.USER -> "user"
                                MessageRole.ASSISTANT -> "model"
                                else -> null
                            } ?: return@mapNotNull null
                            ContextMessage(role, message.content.takeLast(MAX_HISTORY_CHARS))
                        }
                )
            }
            this.listener = listener
            previewResult = result
        }
        listener.onPhaseChanged(VoicePhase.THINKING)
        connect()
        if (preview && previewText.isNullOrBlank()) {
            failSession("Ses örneği oluşturulamadı.", retry = false)
        }
    }

    private fun connect() {
        val generation = sessionGeneration
        val attempt = synchronized(stateLock) {
            connectionAttempt += 1
            connectionAttempt
        }
        scope.launch(ioDispatcher) {
            try {
                val token = requestEphemeralToken()
                if (!isCurrent(generation, attempt)) return@launch
                val websocketUrl = HttpUrl.Builder()
                    .scheme("wss")
                    .host("generativelanguage.googleapis.com")
                    .addPathSegments(
                        "ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContentConstrained"
                    )
                    .addQueryParameter("access_token", token)
                    .build()
                val request = Request.Builder().url(websocketUrl).build()
                val openedSocket = httpClient.newWebSocket(
                    request,
                    createWebSocketListener(generation, attempt)
                )
                synchronized(stateLock) {
                    if (active && sessionGeneration == generation && connectionAttempt == attempt &&
                        !reconnectScheduled
                    ) {
                        socket = openedSocket
                    } else {
                        openedSocket.cancel()
                    }
                }
            } catch (exception: Exception) {
                if (isCurrent(generation, attempt)) {
                    scheduleReconnect(generation, attempt, describeConnectionError(exception))
                }
            }
        }
    }

    private fun createWebSocketListener(
        generation: Int,
        attempt: Int
    ) = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
            if (!isCurrent(generation, attempt)) {
                webSocket.cancel()
                return
            }
            if (!webSocket.send(createSetupMessage().toString())) {
                scheduleReconnect(generation, attempt, "Gemini Live bağlantısı başlatılamadı.")
            }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (!isCurrent(generation, attempt)) return
            try {
                handleServerMessage(webSocket, generation, text)
            } catch (exception: Exception) {
                Log.e(TAG, "Could not process Gemini Live message.", exception)
                failSession("Gemini Live yanıtı okunamadı.", retry = true, generation = generation)
            }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: okhttp3.Response?) {
            if (isCurrent(generation, attempt)) {
                when (response?.code) {
                    401, 403 -> failSession(
                        "Gemini erişimi reddedildi. Sunucudaki API anahtarını kontrol edin.",
                        retry = false,
                        generation = generation
                    )
                    429 -> failSession(
                        "Gemini istek sınırı aşıldı. Biraz bekleyip tekrar deneyin.",
                        retry = false,
                        generation = generation
                    )
                    400, 404 -> failSession(
                        "Gemini Live bağlantısı reddedildi. Modelin ve API erişiminin etkin olduğunu doğrulayın.",
                        retry = false,
                        generation = generation
                    )
                    else -> scheduleReconnect(generation, attempt, describeConnectionError(t))
                }
            }
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            if (isCurrent(generation, attempt)) {
                scheduleReconnect(generation, attempt, "Gemini Live bağlantısı kapandı ($code).")
            }
        }
    }

    private fun createSetupMessage(): JSONObject {
        val prebuiltVoice = JSONObject().put("voiceName", voiceName)
        val voiceConfig = JSONObject().put(
            "prebuiltVoiceConfig",
            prebuiltVoice
        )
        val speechConfig = JSONObject()
            .put("languageCode", "tr-TR")
            .put("voiceConfig", voiceConfig)
        val generationConfig = JSONObject().put(
            "responseModalities",
            JSONArray().put("AUDIO")
        )
        val systemInstruction = JSONObject().put(
            "parts",
            JSONArray().put(
                JSONObject().put("text", TURKISH_SYSTEM_INSTRUCTION)
            )
        )
        return JSONObject().put(
            "setup",
            JSONObject()
                .put("model", "models/$LIVE_MODEL")
                .put("generationConfig", generationConfig)
                .put("speechConfig", speechConfig)
                .put("inputAudioTranscription", JSONObject())
                .put("outputAudioTranscription", JSONObject())
                .put("systemInstruction", systemInstruction)
        )
    }

    private fun handleServerMessage(webSocket: WebSocket, generation: Int, raw: String) {
        val response = JSONObject(raw)
        response.optJSONObject("error")?.let { error ->
            val code = error.optInt("code", 0)
            failSession(
                when (code) {
                    401, 403 -> "Gemini erişimi reddedildi. Sunucudaki API anahtarını kontrol edin."
                    429 -> "Gemini istek sınırı aşıldı. Biraz bekleyip tekrar deneyin."
                    else -> "Gemini Live bağlantısında hata oluştu."
                },
                retry = code == 0 || code >= 500,
                generation = generation
            )
            return
        }

        if (response.has("setupComplete")) {
            val wasReconnecting = reconnectCount > 0
            try {
                if (!sendConversationHistory(webSocket, generation)) {
                    scheduleReconnect(generation, connectionAttempt, "Sohbet geçmişi Gemini'ye gönderilemedi.")
                    return
                }
                if (wasReconnecting) listener?.onConnectionRestored()
                if (isPreview) {
                    startAudioTrack()
                    val message = createClientContent(previewPrompt.orEmpty(), turnComplete = true)
                    if (!webSocket.send(message.toString())) {
                        scheduleReconnect(generation, connectionAttempt, "Ses örneği gönderilemedi.")
                        return
                    }
                } else {
                    startAudioTrack()
                    startMicrophone(generation)
                    listener?.onPhaseChanged(if (muted) VoicePhase.MUTED else VoicePhase.LISTENING)
                }
                reconnectCount = 0
            } catch (exception: Exception) {
                failSession(
                    exception.message ?: "Ses oturumu başlatılamadı.",
                    retry = false,
                    generation = generation
                )
            }
            return
        }

        if (response.has("goAway")) {
            scheduleReconnect(generation, connectionAttempt, "Gemini Live bağlantısı yenileniyor.")
            return
        }

        val content = response.optJSONObject("serverContent") ?: return
        if (content.optBoolean("interrupted")) {
            suppressPlayback = false
            turnProducedAudio = false
            flushPlayback()
            listener?.onPhaseChanged(if (muted) VoicePhase.MUTED else VoicePhase.THINKING)
        }

        appendTranscript(
            content.optJSONObject("inputTranscription"),
            isUser = true,
            generation = generation
        )
        appendTranscript(
            content.optJSONObject("outputTranscription"),
            isUser = false,
            generation = generation
        )

        val modelTurn = content.optJSONObject("modelTurn")
        val parts = modelTurn?.optJSONArray("parts")
        if (parts != null && !suppressPlayback) {
            for (index in 0 until parts.length()) {
                val inlineData = parts.optJSONObject(index)?.optJSONObject("inlineData") ?: continue
                val encoded = inlineData.optString("data").takeIf { it.isNotBlank() } ?: continue
                val audio = Base64.decode(encoded, Base64.DEFAULT)
                queueAudio(audio, generation)
            }
        }

        if (content.optBoolean("turnComplete")) {
            val (userText, assistantText) = synchronized(stateLock) {
                val user = inputTranscript.toString().trim()
                val assistant = outputTranscript.toString().trim()
                inputTranscript.setLength(0)
                outputTranscript.setLength(0)
                user to assistant
            }
            if (!isCurrentSession(generation)) return
            if (userText.isNotEmpty() || assistantText.isNotEmpty()) {
                appendConversationHistory(userText, assistantText)
                listener?.onTurnComplete(userText, assistantText)
            }
            if (isPreview) {
                if (turnProducedAudio) {
                    schedulePlaybackDrain(generation, preview = true)
                } else {
                    failSession(
                        "Ses örneği sesli yanıt içermiyor. Bağlantıyı kontrol edip tekrar deneyin.",
                        retry = false,
                        generation = generation
                    )
                }
            } else if (turnProducedAudio) {
                schedulePlaybackDrain(generation, preview = false)
            } else {
                listener?.onPhaseChanged(if (muted) VoicePhase.MUTED else VoicePhase.LISTENING)
            }
            turnProducedAudio = false
        }
    }

    private fun appendTranscript(
        transcription: JSONObject?,
        isUser: Boolean,
        generation: Int
    ) {
        val text = transcription?.optString("text")?.takeIf { it.isNotBlank() } ?: return
        val transcript = synchronized(stateLock) {
            val target = if (isUser) inputTranscript else outputTranscript
            target.append(text)
            target.toString()
        }
        if (!isCurrentSession(generation)) return
        listener?.onTranscriptChanged(isUser, transcript)
        if (isUser) {
            listener?.onPhaseChanged(VoicePhase.THINKING)
        } else {
            listener?.onPhaseChanged(VoicePhase.SPEAKING)
        }
    }

    private fun sendConversationHistory(webSocket: WebSocket, generation: Int): Boolean {
        if (isPreview) return true
        val history = synchronized(stateLock) { conversationHistory.toList() }
        if (history.isEmpty()) return true
        val turns = JSONArray()
        history.forEach { message ->
            turns.put(
                JSONObject()
                    .put("role", message.role)
                    .put("parts", JSONArray().put(JSONObject().put("text", message.text)))
            )
        }
        return webSocket.send(
            JSONObject()
                .put(
                    "clientContent",
                    JSONObject()
                        .put("turns", turns)
                        .put("turnComplete", false)
                )
                .toString()
        ) && isCurrentSession(generation)
    }

    private fun appendConversationHistory(userText: String, assistantText: String) {
        synchronized(stateLock) {
            if (userText.isNotBlank()) conversationHistory += ContextMessage("user", userText)
            if (assistantText.isNotBlank()) conversationHistory += ContextMessage("model", assistantText)
            while (conversationHistory.size > MAX_HISTORY_MESSAGES) {
                conversationHistory.removeAt(0)
            }
        }
    }

    private fun createClientContent(text: String, turnComplete: Boolean): JSONObject =
        JSONObject().put(
            "clientContent",
            JSONObject()
                .put(
                    "turns",
                    JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put("parts", JSONArray().put(JSONObject().put("text", text)))
                    )
                )
                .put("turnComplete", turnComplete)
        )

    private fun requestEphemeralToken(): String {
        val base = backendUrl.toHttpUrlOrNull()
            ?: throw IOException("Sesli görüşme sunucusu adresi geçersiz.")
        val tokenUrl = base.newBuilder()
            .addPathSegments("api/live-token")
            .build()
        val body = JSONObject().put("voiceName", voiceName).toString()
            .toRequestBody(jsonMediaType)
        val request = Request.Builder()
            .url(tokenUrl)
            .post(body)
            .build()
        val call = httpClient.newCall(request)
        call.timeout().timeout(20, TimeUnit.SECONDS)
        call.execute().use { response ->
            val responseBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val detail = runCatching {
                    JSONObject(responseBody).optString("error").takeIf { it.isNotBlank() }
                }.getOrNull()
                throw IOException(
                    detail ?: when (response.code) {
                        404 -> "Sesli görüşme sunucusu bulunamadı. Adresi kontrol edin."
                        429 -> "Çok sık istek gönderildi. Biraz sonra tekrar deneyin."
                        502, 503 -> "Gemini bağlantısı şu anda kullanılamıyor."
                        else -> "Sesli görüşme sunucusu hata verdi (${response.code})."
                    }
                )
            }
            val token = JSONObject(responseBody).optString("token")
            if (token.isBlank()) throw IOException("Sunucu geçici bağlantı anahtarı döndürmedi.")
            return token
        }
    }

    @SuppressLint("MissingPermission")
    private fun startMicrophone(generation: Int) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            throw IOException("Mikrofon izni verilmedi. Uygulama ayarlarından izin verin.")
        }
        val minBuffer = AudioRecord.getMinBufferSize(
            INPUT_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuffer <= 0) throw IOException("Bu cihaz 16 kHz mikrofon kaydını desteklemiyor.")
        val recorder = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(INPUT_SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuffer * 2, INPUT_CHUNK_BYTES * 4))
            .build()
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            throw IOException("Mikrofon başlatılamadı.")
        }

        audioRecord = recorder
        enableEchoCancellation(recorder)
        recorder.startRecording()
        captureThread = Thread(
            { captureAudio(recorder, generation) },
            "GeminiLiveMicrophone"
        ).apply { start() }
    }

    private fun enableEchoCancellation(recorder: AudioRecord) {
        if (!AcousticEchoCanceler.isAvailable()) {
            listener?.onWarning(
                "Bu cihazda yankı engelleme bulunamadı. Kulaklık kullanmanız önerilir."
            )
            return
        }
        try {
            echoCanceler = AcousticEchoCanceler.create(recorder.audioSessionId)?.apply {
                enabled = true
            }
            if (echoCanceler?.enabled != true) {
                listener?.onWarning(
                    "Yankı engelleme açılamadı. Kulaklık kullanmanız önerilir."
                )
            }
        } catch (exception: Exception) {
            Log.w(TAG, "Acoustic echo cancellation could not be enabled.", exception)
            listener?.onWarning("Yankı engelleme açılamadı. Kulaklık kullanmanız önerilir.")
        }
    }

    private fun captureAudio(recorder: AudioRecord, generation: Int) {
        val samples = ShortArray(INPUT_CHUNK_SAMPLES)
        val bytes = ByteArray(INPUT_CHUNK_BYTES)
        while (active && isCurrentSession(generation)) {
            val count = try {
                recorder.read(samples, 0, samples.size, AudioRecord.READ_BLOCKING)
            } catch (exception: IllegalStateException) {
                Log.e(TAG, "Microphone read failed.", exception)
                failSession("Mikrofon sesi okunamadı.", retry = true, generation = generation)
                break
            }
            if (count <= 0) {
                if (count < 0) {
                    failSession("Mikrofon kaydı kesildi.", retry = true, generation = generation)
                    break
                }
                continue
            }

            var squareSum = 0.0
            for (index in 0 until count) {
                val sample = samples[index].toInt()
                squareSum += sample * sample
                bytes[index * 2] = (sample and 0xff).toByte()
                bytes[index * 2 + 1] = (sample shr 8).toByte()
            }
            listener?.onAudioLevelChanged(
                ((kotlin.math.sqrt(squareSum / count) / Short.MAX_VALUE).toFloat()).coerceIn(0f, 1f)
            )
            if (muted) continue

            val audio = JSONObject()
                .put(
                    "audio",
                    JSONObject()
                        .put("data", Base64.encodeToString(bytes, 0, count * 2, Base64.NO_WRAP))
                        .put("mimeType", "audio/pcm;rate=$INPUT_SAMPLE_RATE")
                )
            val message = JSONObject().put("realtimeInput", audio)
            val currentSocket = socket
            if (currentSocket == null || !currentSocket.send(message.toString())) {
                scheduleReconnect(generation, connectionAttempt, "Ses Gemini'ye gönderilemedi.")
                break
            }
        }
    }

    private fun startAudioTrack() {
        val minBuffer = AudioTrack.getMinBufferSize(
            OUTPUT_SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuffer <= 0) throw IOException("Bu cihaz 24 kHz ses oynatımını desteklemiyor.")
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(OUTPUT_SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(maxOf(minBuffer * 2, OUTPUT_CHUNK_MIN_BYTES))
            .build()
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            track.release()
            throw IOException("Telefonun ses çıkışı başlatılamadı.")
        }
        track.play()
        audioTrack = track
        writtenFrames.set(0L)
    }

    private fun queueAudio(data: ByteArray, generation: Int) {
        if (data.isEmpty()) return
        turnProducedAudio = true
        listener?.onPhaseChanged(VoicePhase.SPEAKING)
        val evenLength = data.size - data.size % 2
        if (evenLength == 0) return
        val audio = if (evenLength == data.size) data else data.copyOf(evenLength)
        val playbackId = playbackGeneration.get()
        audioWriter.execute {
            if (!isCurrentSession(generation) || playbackId != playbackGeneration.get()) return@execute
            val track = audioTrack ?: return@execute
            var offset = 0
            while (offset < audio.size && isCurrentSession(generation) &&
                playbackId == playbackGeneration.get()
            ) {
                val written = track.write(
                    audio,
                    offset,
                    audio.size - offset,
                    AudioTrack.WRITE_BLOCKING
                )
                if (written <= 0) {
                    failSession("Ses hoparlörden çalınamadı.", retry = true, generation = generation)
                    return@execute
                }
                offset += written
                writtenFrames.addAndGet(written / 2L)
            }
        }
    }

    private fun schedulePlaybackDrain(generation: Int, preview: Boolean) {
        waitingForPlaybackDrain = true
        val playbackId = playbackGeneration.get()
        audioWriter.execute {
            if (!isCurrentSession(generation) || playbackId != playbackGeneration.get()) return@execute
            val track = audioTrack
            if (track == null) {
                completePlaybackDrain(generation, preview, playbackId)
                return@execute
            }
            val marker = writtenFrames.get().toInt()
            val playbackHead = track.playbackHeadPosition
            if (marker == playbackHead || marker < 0) {
                completePlaybackDrain(generation, preview, playbackId)
                return@execute
            }
            track.setPlaybackPositionUpdateListener(object : AudioTrack.OnPlaybackPositionUpdateListener {
                override fun onMarkerReached(track: AudioTrack) {
                    completePlaybackDrain(generation, preview, playbackId)
                }

                override fun onPeriodicNotification(track: AudioTrack) = Unit
            })
            val markerStatus = track.setNotificationMarkerPosition(marker)
            if (markerStatus != AudioTrack.SUCCESS) {
                Log.w(TAG, "AudioTrack marker unavailable; polling playback position.")
            }
            waitForPlaybackMarker(generation, track, marker, preview, playbackId)
        }
    }

    private fun waitForPlaybackMarker(
        generation: Int,
        track: AudioTrack,
        marker: Int,
        preview: Boolean,
        playbackId: Int
    ) {
        scope.launch {
            val deadline = System.currentTimeMillis() + PLAYBACK_DRAIN_TIMEOUT_MS
            while (isCurrentSession(generation) && playbackGeneration.get() == playbackId &&
                waitingForPlaybackDrain
            ) {
                if (track.playbackHeadPosition >= marker) {
                    completePlaybackDrain(generation, preview, playbackId)
                    return@launch
                }
                if (System.currentTimeMillis() >= deadline) {
                    failSession(
                        "Ses oynatımı tamamlanamadı. Ses çıkışını kontrol edip yeniden deneyin.",
                        retry = true,
                        generation = generation
                    )
                    return@launch
                }
                delay(30L)
            }
        }
    }

    private fun completePlaybackDrain(generation: Int, preview: Boolean, playbackId: Int) {
        if (!isCurrentSession(generation) || playbackGeneration.get() != playbackId) return
        waitingForPlaybackDrain = false
        if (preview) {
            previewResult?.complete(Unit)
            stop()
        } else {
            listener?.onPhaseChanged(if (muted) VoicePhase.MUTED else VoicePhase.LISTENING)
        }
    }

    private fun flushPlayback() {
        val playbackId = playbackGeneration.incrementAndGet()
        val track = audioTrack ?: return
        waitingForPlaybackDrain = false
        audioWriter.execute {
            if (playbackGeneration.get() != playbackId || audioTrack !== track) return@execute
            try {
                track.pause()
                track.flush()
                track.play()
                writtenFrames.set(track.playbackHeadPosition.toLong())
            } catch (exception: IllegalStateException) {
                Log.w(TAG, "Could not flush Live audio playback.", exception)
            }
        }
    }

    private fun scheduleReconnect(generation: Int, attempt: Int, message: String) {
        synchronized(stateLock) {
            if (!active || sessionGeneration != generation || connectionAttempt != attempt ||
                reconnectScheduled
            ) {
                return
            }
            if (isPreview || reconnectCount >= MAX_RECONNECTS) {
                failSession(
                    if (isPreview) message else "Bağlantı yeniden kurulamadı. $message",
                    retry = false,
                    generation = generation
                )
                return
            }
            reconnectScheduled = true
            reconnectCount += 1
            socket?.close(1001, "Reconnecting")
            socket = null
        }
        listener?.onError(
            "Bağlantı koptu. Yeniden bağlanılıyor (${reconnectCount}/$MAX_RECONNECTS)…",
            true
        )
        listener?.onPhaseChanged(VoicePhase.THINKING)
        releaseAudioResources()
        reconnectJob = scope.launch {
            delay(RECONNECT_DELAY_MS * (1L shl (reconnectCount - 1)))
            synchronized(stateLock) {
                reconnectScheduled = false
                if (!active || sessionGeneration != generation) return@launch
            }
            connect()
        }
    }

    private fun failSession(
        message: String,
        retry: Boolean,
        generation: Int = sessionGeneration
    ) {
        if (!isCurrentSession(generation)) return
        if (retry) {
            scheduleReconnect(generation, connectionAttempt, message)
            return
        }
        synchronized(stateLock) {
            if (sessionGeneration == generation) {
                active = false
                sessionGeneration += 1
                socket?.close(1000, "Session failed")
                socket = null
            }
        }
        listener?.onPhaseChanged(VoicePhase.AUDIO_ERROR)
        listener?.onError(message, false)
        previewResult?.completeExceptionally(IOException(message))
        previewResult = null
        releaseAudioResources()
    }

    private fun describeConnectionError(error: Throwable): String =
        when (error) {
            is java.net.UnknownHostException ->
                "Sunucuya ulaşılamadı. İnternet bağlantısını ve sunucu adresini kontrol edin."
            is java.net.SocketTimeoutException -> "Sunucu yanıt vermedi. Biraz sonra tekrar deneyin."
            else -> error.message?.takeIf { it.contains("Sesli") || it.contains("Gemini") }
                ?: "Gemini Live sunucusuna bağlanılamadı."
        }

    private fun isCurrent(generation: Int, attempt: Int): Boolean =
        active && sessionGeneration == generation && connectionAttempt == attempt

    private fun isCurrentSession(generation: Int): Boolean =
        active && sessionGeneration == generation

    private fun releaseAudioResources() {
        val recorder = audioRecord
        audioRecord = null
        try {
            if (recorder?.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop()
        } catch (exception: IllegalStateException) {
            Log.w(TAG, "Microphone was already stopped.", exception)
        }
        captureThread?.interrupt()
        captureThread = null
        recorder?.release()
        try {
            echoCanceler?.release()
        } catch (exception: IllegalStateException) {
            Log.w(TAG, "Echo canceler was already released.", exception)
        }
        echoCanceler = null
        val track = audioTrack
        audioTrack = null
        audioWriter.execute {
            if (track != null) {
                try {
                    track.pause()
                    track.flush()
                } catch (exception: IllegalStateException) {
                    Log.w(TAG, "Audio track was already stopped.", exception)
                }
                track.release()
            }
        }
    }

    private companion object {
        const val TAG = "GeminiLiveSession"
        const val LIVE_MODEL = "gemini-4-live"
        const val INPUT_SAMPLE_RATE = 16_000
        const val OUTPUT_SAMPLE_RATE = 24_000
        const val INPUT_CHUNK_SAMPLES = 320
        const val INPUT_CHUNK_BYTES = INPUT_CHUNK_SAMPLES * 2
        const val OUTPUT_CHUNK_MIN_BYTES = 8_192
        const val MAX_RECONNECTS = 5
        const val RECONNECT_DELAY_MS = 1_000L
        const val PREVIEW_TIMEOUT_MS = 30_000L
        const val PLAYBACK_DRAIN_TIMEOUT_MS = 120_000L
        const val MAX_HISTORY_MESSAGES = 10
        const val MAX_HISTORY_CHARS = 4_000
        const val TURKISH_SYSTEM_INSTRUCTION =
            "Neşeli, meraklı, sıcak bir yardımcısın. Türkçe, canlı bir tonla, kısa ve sade cümlelerle konuş. Her yaşa uygun konuş; romantik veya yetişkinlere yönelik içeriğe girme."
    }

    private data class ContextMessage(val role: String, val text: String)
}
