package com.anchorlocal.ui.chat

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anchorlocal.llm.ChatMessage
import com.anchorlocal.llm.LoadedModelSlot
import com.anchorlocal.llm.MessageRole
import com.anchorlocal.llm.ModelManagerState
import com.anchorlocal.ui.theme.AnchorAmber
import com.anchorlocal.ui.theme.AnchorGreen
import com.anchorlocal.voice.VoicePhase
import java.util.Locale

@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    onOpenModelHub: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val modelState by viewModel.modelState.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val micAmplitude by viewModel.micAmplitude.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val context = LocalContext.current

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted) {
            viewModel.onMicPermissionDenied()
        }
    }

    val lastContentLen = uiState.messages.lastOrNull()?.content?.length ?: 0
    LaunchedEffect(uiState.messages.size, lastContentLen) {
        if (uiState.messages.isNotEmpty()) {
            listState.animateScrollToItem(uiState.messages.lastIndex)
        }
    }

    val hasChatModel = modelState.loadedSlot is LoadedModelSlot.Chat

    Column(modifier = modifier.fillMaxSize()) {
        // Voice Mode toolbar strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            FilterChip(
                selected = voiceState.voiceModeEnabled,
                onClick = viewModel::toggleVoiceMode,
                label = {
                    Text(
                        if (voiceState.voiceModeEnabled) "Voice Mode ON" else "Voice Mode",
                        style = MaterialTheme.typography.labelMedium,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = if (voiceState.voiceModeEnabled) {
                            Icons.AutoMirrored.Rounded.VolumeUp
                        } else {
                            Icons.AutoMirrored.Rounded.VolumeOff
                        },
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (voiceState.assetStatus.isReadyForVoiceLoop) {
                        "${voiceState.assetStatus.sttBackendLabel} + Kokoro"
                    } else {
                        "Voice assets missing"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (voiceState.assetStatus.isReadyForVoiceLoop) {
                        AnchorGreen
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                if (voiceState.phase == VoicePhase.SPEAKING) {
                    Spacer(Modifier.width(4.dp))
                    TextButton(onClick = viewModel::stopSpeaking) {
                        Text("Mute")
                    }
                }
            }
        }

        // Voice status / live transcript banner
        if (voiceState.phase != VoicePhase.IDLE || !voiceState.statusMessage.isNullOrBlank()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                color = when (voiceState.phase) {
                    VoicePhase.LISTENING -> AnchorGreen.copy(alpha = 0.14f)
                    VoicePhase.ERROR -> MaterialTheme.colorScheme.errorContainer
                    else -> MaterialTheme.colorScheme.surfaceVariant
                },
                shape = RoundedCornerShape(10.dp),
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = when (voiceState.phase) {
                                VoicePhase.LISTENING -> AnchorGreen
                                VoicePhase.ERROR -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.primary
                            },
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = voiceState.statusMessage ?: voiceState.phase.name,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    if (voiceState.phase == VoicePhase.LISTENING) {
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { (micAmplitude * 4f).coerceIn(0.05f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (voiceState.liveTranscript.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "\"${voiceState.liveTranscript}\"",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Optional banner if model was released by OS memory pressure
        modelState.unloadedForMemoryPressure?.let { unloadedSpec ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                color = AnchorAmber.copy(alpha = 0.14f),
                shape = RoundedCornerShape(12.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "${unloadedSpec.displayName} unloaded on memory pressure.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = { viewModel.reloadUnloadedModel(unloadedSpec) },
                        enabled = !modelState.isTransitioning,
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Reload")
                    }
                }
            }
        }

        // Message list or empty state
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (uiState.messages.isEmpty()) {
                EmptyChatState(
                    modelState = modelState,
                    onOpenModelHub = onOpenModelHub,
                    modifier = Modifier.align(Alignment.Center),
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(uiState.messages, key = { it.id }) { message ->
                        ChatBubble(message = message)
                    }
                }
            }
        }

        // Composer bar with Push-to-Talk mic button
        Surface(
            tonalElevation = 3.dp,
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                if (uiState.messages.isNotEmpty()) {
                    IconButton(onClick = viewModel::clearConversation) {
                        Icon(
                            Icons.Rounded.DeleteSweep,
                            contentDescription = "Clear conversation",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Hold-to-talk offline microphone button
                val pttBg by animateColorAsState(
                    targetValue = if (voiceState.phase == VoicePhase.LISTENING) {
                        AnchorGreen
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                    label = "pttBg",
                )
                Surface(
                    shape = CircleShape,
                    color = pttBg,
                    modifier = Modifier
                        .size(44.dp)
                        .semantics { contentDescription = "Hold to talk offline" }
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    val hasPermission = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO,
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (!hasPermission) {
                                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        return@detectTapGestures
                                    }
                                    val started = viewModel.onPushToTalkStart()
                                    if (started) {
                                        tryAwaitRelease()
                                        viewModel.onPushToTalkRelease()
                                    }
                                },
                            )
                        },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = null,
                            tint = if (voiceState.phase == VoicePhase.LISTENING) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            },
                        )
                    }
                }

                Spacer(Modifier.width(6.dp))

                OutlinedTextField(
                    value = uiState.inputText,
                    onValueChange = viewModel::onInputChanged,
                    modifier = Modifier.weight(1f),
                    enabled = hasChatModel && !modelState.isTransitioning,
                    placeholder = {
                        Text(
                            when (modelState.loadedSlot) {
                                is LoadedModelSlot.Chat ->
                                    if (voiceState.voiceModeEnabled) "Hold mic or type (short voice reply)…"
                                    else "Message AnchorLocal (100% offline)…"
                                is LoadedModelSlot.Embedding -> "Embedding model active — load a Chat model"
                                LoadedModelSlot.None -> "Load a GGUF chat model in Models…"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    },
                    maxLines = 4,
                    shape = RoundedCornerShape(16.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { viewModel.sendMessage() }),
                )

                Spacer(Modifier.width(6.dp))

                if (uiState.isSending) {
                    FilledIconButton(
                        onClick = viewModel::stopGeneration,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                    ) {
                        Icon(Icons.Rounded.StopCircle, contentDescription = "Stop generation")
                    }
                } else {
                    FilledIconButton(
                        onClick = viewModel::sendMessage,
                        enabled = hasChatModel && uiState.inputText.isNotBlank() && !modelState.isTransitioning,
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send message")
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyChatState(
    modelState: ModelManagerState,
    onOpenModelHub: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier
            .padding(24.dp)
            .fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        ),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Rounded.Memory,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = when (modelState.loadedSlot) {
                    is LoadedModelSlot.Chat -> "Ready to chat offline"
                    is LoadedModelSlot.Embedding -> "Embedding model loaded"
                    LoadedModelSlot.None -> "No chat model loaded"
                },
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = when (val slot = modelState.loadedSlot) {
                    is LoadedModelSlot.Chat ->
                        "${slot.spec.displayName} is running locally via Llamatik. Hold the mic for offline voice or type below."
                    is LoadedModelSlot.Embedding ->
                        "${slot.spec.displayName} is reserved for Phase 3 RAG indexing. Load a Chat model to converse."
                    LoadedModelSlot.None ->
                        "Download a verified GGUF model (e.g., Qwen2.5-1.5B) or import a local .gguf file to start."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (modelState.loadedSlot !is LoadedModelSlot.Chat) {
                Spacer(Modifier.height(16.dp))
                Button(onClick = onOpenModelHub) {
                    Text("Open Model Hub")
                }
            }
        }
    }
}

@Composable
private fun ChatBubble(message: ChatMessage) {
    val isUser = message.role == MessageRole.USER
    val bgColor = when {
        message.isError -> MaterialTheme.colorScheme.errorContainer
        isUser -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fgColor = when {
        message.isError -> MaterialTheme.colorScheme.onErrorContainer
        isUser -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
    ) {
        Surface(
            color = bgColor,
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (isUser) 16.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 16.dp,
            ),
            modifier = Modifier.widthIn(max = 310.dp),
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(
                    text = if (message.content.isEmpty() && message.isStreaming) "Thinking…" else message.content,
                    style = MaterialTheme.typography.bodyLarge,
                    color = fgColor,
                )
                if (!isUser && !message.isError && message.metrics != null && message.metrics.tokensGenerated > 0) {
                    Spacer(Modifier.height(6.dp))
                    val m = message.metrics
                    Text(
                        text = String.format(
                            Locale.US,
                            "TTFT %d ms • %d tok • %.1f tok/s%s",
                            m.ttftMs,
                            m.tokensGenerated,
                            m.tokensPerSecond,
                            if (message.isStreaming) " • live" else "",
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    )
                }
            }
        }
    }
}
