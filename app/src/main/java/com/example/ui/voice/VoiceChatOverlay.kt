package com.example.ui.voice

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.ThemeMode
import com.example.ui.theme.ChatShapes
import com.example.ui.theme.DarkBackground
import com.example.ui.theme.LumenBlue
import com.example.ui.theme.LumenPink
import com.example.ui.theme.LumenTheme
import com.example.ui.theme.LumenViolet

/**
 * Gemini Live sesli görüşmesinin durumunu ve metin dökümlerini gösterir.
 */
@Composable
fun VoiceChatOverlay(
    visible: Boolean,
    phase: VoicePhase,
    audioLevel: Float,
    isMuted: Boolean,
    liveTranscript: String,
    captionText: String,
    onToggleMute: () -> Unit,
    onInterruptClick: () -> Unit,
    onRequestPermission: () -> Unit,
    onClose: () -> Unit,
    isDemoMode: Boolean = false,
    canRetrySpeech: Boolean = false,
    canResumeListening: Boolean = true,
    onRetrySpeechOutput: () -> Unit = {},
    errorMessage: String? = null,
    warningMessage: String? = null,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(260)) + slideInVertically(tween(300)) { it / 6 },
        exit = fadeOut(tween(220)) + slideOutVertically(tween(240)) { it / 6 },
        modifier = modifier.fillMaxSize()
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            DarkBackground.copy(alpha = 0.96f),
                            Color(0xFF0F1222).copy(alpha = 0.98f),
                            DarkBackground
                        )
                    )
                )
                .statusBarsPadding()
                .navigationBarsPadding()
                .testTag("voice_chat_overlay")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    shape = ChatShapes.Pill,
                    color = Color.White.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = LumenBlue,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(id = R.string.voice_live_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White
                        )
                        if (isDemoMode) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(id = R.string.voice_demo_mode),
                                style = MaterialTheme.typography.labelSmall,
                                color = LumenBlue
                            )
                        }
                    }
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .widthIn(max = 460.dp)
                ) {
                    VoiceOrbView(
                        phase = phase,
                        audioLevel = audioLevel,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(
                                enabled = phase == VoicePhase.SPEAKING || phase == VoicePhase.IDLE
                            ) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onInterruptClick()
                            }
                    )

                    Spacer(modifier = Modifier.height(20.dp))

                    val phaseLabel = stringResource(
                        id = when (phase) {
                            VoicePhase.LISTENING -> R.string.voice_phase_listening
                            VoicePhase.THINKING -> R.string.voice_phase_thinking
                            VoicePhase.SPEAKING -> R.string.voice_phase_speaking
                            VoicePhase.MUTED -> R.string.voice_phase_muted
                            VoicePhase.IDLE -> R.string.voice_phase_idle
                            VoicePhase.PERMISSION_DENIED -> R.string.voice_phase_permission_title
                            VoicePhase.UNAVAILABLE -> R.string.voice_unavailable
                            VoicePhase.AUDIO_ERROR -> R.string.voice_audio_error
                        }
                    )

                    AnimatedContent(
                        targetState = phaseLabel,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "voice_phase_label"
                    ) { text ->
                        Text(
                            text = text,
                            style = MaterialTheme.typography.titleLarge.copy(
                                brush = if (phase == VoicePhase.LISTENING || phase == VoicePhase.SPEAKING || phase == VoicePhase.THINKING) {
                                    Brush.horizontalGradient(listOf(LumenBlue, LumenViolet, LumenPink))
                                } else {
                                    Brush.horizontalGradient(listOf(Color.White, Color(0xFFCBD5E1)))
                                }
                            ),
                            textAlign = TextAlign.Center
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    if (phase == VoicePhase.PERMISSION_DENIED) {
                        Text(
                            text = stringResource(id = R.string.voice_phase_permission_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFB3BCD0),
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(
                            onClick = onRequestPermission,
                            modifier = Modifier.testTag("voice_grant_permission_button")
                        ) {
                            Text(text = stringResource(id = R.string.voice_grant_permission))
                        }
                    } else {
                        val displayCaption = when {
                            phase == VoicePhase.LISTENING && liveTranscript.isNotBlank() -> liveTranscript
                            captionText.isNotBlank() -> captionText
                            else -> stringResource(id = R.string.voice_hint_speak)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(108.dp)
                                .verticalScroll(rememberScrollState()),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            Text(
                                text = displayCaption,
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (liveTranscript.isNotBlank() || captionText.isNotBlank()) {
                                    Color(0xFFEAF0FC)
                                } else {
                                    Color(0xFF8E9AB4)
                                },
                                textAlign = TextAlign.Center
                            )
                        }
                        if (phase == VoicePhase.AUDIO_ERROR) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = errorMessage
                                    ?: stringResource(id = R.string.voice_audio_error_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFFFB4AB),
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(
                                onClick = onRetrySpeechOutput,
                                enabled = canRetrySpeech || canResumeListening,
                                modifier = Modifier.testTag("voice_retry_speech_button")
                            ) {
                                Text(
                                    text = stringResource(
                                        id = if (canRetrySpeech) {
                                            R.string.voice_retry_speech
                                        } else if (canResumeListening) {
                                            R.string.voice_resume_listening
                                        } else {
                                            R.string.voice_waiting_for_reply
                                        }
                                    )
                                )
                            }
                        }
                        warningMessage?.let { warning ->
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = warning,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFFFD180),
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(bottom = 12.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = if (isMuted) Color.White else Color.White.copy(alpha = 0.12f),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(60.dp)
                            .clip(CircleShape)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleMute()
                            }
                            .testTag("voice_mute_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                                contentDescription = stringResource(
                                    id = if (isMuted) R.string.voice_unmute else R.string.voice_mute
                                ),
                                tint = if (isMuted) DarkBackground else Color.White,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }

                    if (phase == VoicePhase.SPEAKING) {
                        Surface(
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.16f),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(60.dp)
                                .clip(CircleShape)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onInterruptClick()
                                }
                                .testTag("voice_interrupt_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Pause,
                                    contentDescription = stringResource(id = R.string.voice_interrupt),
                                    tint = Color.White,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(60.dp)
                            .clip(CircleShape)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onClose()
                            }
                            .testTag("voice_close_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(id = R.string.voice_close),
                                tint = Color.White,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun VoiceChatOverlayPreview() {
    LumenTheme(themeMode = ThemeMode.DARK) {
        VoiceChatOverlay(
            visible = true,
            phase = VoicePhase.LISTENING,
            audioLevel = 0.65f,
            isMuted = false,
            liveTranscript = "Kotlin Flow ile geri sayım nasıl yapılır?",
            captionText = "",
            onToggleMute = {},
            onInterruptClick = {},
            onRequestPermission = {},
            onClose = {}
        )
    }
}
