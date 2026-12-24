package com.anchorlocal.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.anchorlocal.AppContainer
import com.anchorlocal.llm.ChatMessage
import com.anchorlocal.llm.GenerationResult
import com.anchorlocal.llm.LoadedModelSlot
import com.anchorlocal.llm.MessageRole
import com.anchorlocal.llm.ModelManager
import com.anchorlocal.llm.ModelSpec
import com.anchorlocal.voice.VoiceAudioRecorder
import com.anchorlocal.voice.VoiceController
import com.anchorlocal.voice.VoicePrompt
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChatUiState(
    val messages: List<ChatMessage> = emptyList(),
    val inputText: String = "",
    val isSending: Boolean = false,
)

class ChatViewModel(
    private val modelManager: ModelManager,
    private val voiceController: VoiceController,
) : ViewModel() {
    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    val modelState = modelManager.state
    val voiceState = voiceController.state

    private val audioRecorder = VoiceAudioRecorder()
    val micAmplitude: StateFlow<Float> = audioRecorder.amplitude

    private var generationJob: Job? = null

    fun onInputChanged(value: String) {
        _uiState.update { it.copy(inputText = value) }
    }

    fun toggleVoiceMode() {
        voiceController.refreshAssetStatus()
        voiceController.toggleVoiceMode()
    }

    fun onMicPermissionDenied() {
        voiceController.stopSpeaking()
        _uiState.update { it.copy(inputText = it.inputText) }
    }

    fun onPushToTalkStart(): Boolean {
        voiceController.refreshAssetStatus()
        if (audioRecorder.start()) {
            voiceController.onListeningStarted()
            return true
        }
        return false
    }

    fun onPushToTalkRelease() {
        if (!audioRecorder.isRecording) return
        val samples = audioRecorder.stopAndDrainFloatSamples()
        viewModelScope.launch {
            val result = voiceController.transcribeCapturedAudio(samples)
            result.onSuccess { transcript ->
                if (transcript.isNotBlank()) {
                    _uiState.update { it.copy(inputText = transcript) }
                    if (modelManager.state.value.loadedSlot is LoadedModelSlot.Chat) {
                        voiceController.setVoiceMode(true)
                        sendMessage()
                    }
                }
            }
        }
    }

    fun stopSpeaking() {
        voiceController.stopSpeaking()
    }

    fun sendMessage() {
        val text = _uiState.value.inputText.trim()
        if (text.isEmpty() || _uiState.value.isSending) return
        if (modelManager.state.value.loadedSlot !is LoadedModelSlot.Chat) return

        val voiceMode = voiceController.state.value.voiceModeEnabled
        val systemPrompt = VoicePrompt.systemPromptFor(voiceMode)

        val userMessage = ChatMessage(role = MessageRole.USER, content = text)
        val assistantMessage = ChatMessage(
            role = MessageRole.ASSISTANT,
            content = "",
            isStreaming = true,
        )
        val historyForPrompt = _uiState.value.messages + userMessage

        _uiState.update {
            it.copy(
                messages = it.messages + userMessage + assistantMessage,
                inputText = "",
                isSending = true,
            )
        }

        generationJob = viewModelScope.launch {
            val deltaChannel = Channel<String>(Channel.UNLIMITED)
            var ttsConsumerJob: Job? = null
            if (voiceMode) {
                voiceController.beginSpeechStream()
                ttsConsumerJob = launch {
                    for (delta in deltaChannel) {
                        voiceController.onAssistantTokenDelta(delta)
                    }
                    voiceController.finishSpeechStream()
                }
            }

            var consumedLen = 0
            val result = modelManager.generateChatStream(
                history = historyForPrompt,
                systemPrompt = systemPrompt,
                onToken = { partial, liveMetrics ->
                    if (voiceMode && partial.length > consumedLen) {
                        deltaChannel.trySend(partial.substring(consumedLen))
                        consumedLen = partial.length
                    }
                    updateAssistantMessage(assistantMessage.id) { msg ->
                        msg.copy(
                            content = partial,
                            isStreaming = true,
                            metrics = liveMetrics,
                        )
                    }
                },
            )

            deltaChannel.close()
            if (result is GenerationResult.Completed) {
                ttsConsumerJob?.join()
            } else {
                ttsConsumerJob?.cancel()
                voiceController.stopSpeaking()
            }

            when (result) {
                is GenerationResult.Completed -> {
                    updateAssistantMessage(assistantMessage.id) { msg ->
                        msg.copy(
                            content = result.text.ifBlank { "(Empty response)" },
                            isStreaming = false,
                            metrics = result.metrics,
                        )
                    }
                }
                is GenerationResult.Cancelled -> {
                    updateAssistantMessage(assistantMessage.id) { msg ->
                        val suffix = if (result.partialText.isBlank()) "[Stopped]" else "${result.partialText} [Stopped]"
                        msg.copy(
                            content = suffix,
                            isStreaming = false,
                            metrics = result.metrics,
                        )
                    }
                }
                is GenerationResult.Failed -> {
                    updateAssistantMessage(assistantMessage.id) { msg ->
                        msg.copy(
                            content = "Error: ${result.message}",
                            isStreaming = false,
                            isError = true,
                        )
                    }
                }
            }
            _uiState.update { it.copy(isSending = false) }
        }
    }

    fun stopGeneration() {
        modelManager.requestCancelGeneration()
        voiceController.stopSpeaking()
    }

    fun clearConversation() {
        if (_uiState.value.isSending) {
            stopGeneration()
        }
        voiceController.stopSpeaking()
        _uiState.update { ChatUiState() }
    }

    fun reloadUnloadedModel(spec: ModelSpec) {
        viewModelScope.launch {
            modelManager.loadChatModel(spec)
        }
    }

    private fun updateAssistantMessage(id: String, transform: (ChatMessage) -> ChatMessage) {
        _uiState.update { current ->
            current.copy(
                messages = current.messages.map { if (it.id == id) transform(it) else it },
            )
        }
    }

    override fun onCleared() {
        if (audioRecorder.isRecording) {
            audioRecorder.stopAndDrainFloatSamples()
        }
        generationJob?.cancel()
        super.onCleared()
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            ChatViewModel(container.modelManager, container.voiceController) as T
    }
}
