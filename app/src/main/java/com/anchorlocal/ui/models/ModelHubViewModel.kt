package com.anchorlocal.ui.models

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.anchorlocal.AppContainer
import com.anchorlocal.data.DeviceMemorySnapshot
import com.anchorlocal.data.MemoryInfoProvider
import com.anchorlocal.data.PreferencesStore
import com.anchorlocal.data.RamFitAssessment
import com.anchorlocal.data.RamFitScorer
import com.anchorlocal.llm.DownloadState
import com.anchorlocal.llm.LoadedModelSlot
import com.anchorlocal.llm.ModelDownloader
import com.anchorlocal.llm.ModelManager
import com.anchorlocal.llm.ModelRole
import com.anchorlocal.llm.ModelSpec
import com.anchorlocal.llm.ModelStorage
import com.anchorlocal.llm.StrictOfflinePolicy
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ModelCardUi(
    val spec: ModelSpec,
    val isInstalled: Boolean,
    val partialBytes: Long,
    val isLoaded: Boolean,
    val downloadState: DownloadState,
    val ramFit: RamFitAssessment,
)

data class ModelHubUiState(
    val models: List<ModelCardUi> = emptyList(),
    val isImporting: Boolean = false,
    val bannerMessage: String? = null,
    val bannerIsError: Boolean = false,
)

class ModelHubViewModel(
    private val curatedModels: List<ModelSpec>,
    private val preferencesStore: PreferencesStore,
    private val memoryInfoProvider: MemoryInfoProvider,
    private val storage: ModelStorage,
    private val downloader: ModelDownloader,
    private val modelManager: ModelManager,
    private val offlinePolicy: StrictOfflinePolicy,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ModelHubUiState())
    val uiState: StateFlow<ModelHubUiState> = _uiState.asStateFlow()

    val modelState = modelManager.state
    val strictOfflineEnabled = offlinePolicy.enabled

    private var importedModels: List<ModelSpec> = preferencesStore.loadImportedModels()
    private val downloadJobs = mutableMapOf<String, Job>()

    init {
        refreshCatalog()
        viewModelScope.launch {
            downloader.states.collect { refreshCatalog() }
        }
        viewModelScope.launch {
            modelManager.state.collect { refreshCatalog() }
        }
    }

    fun refreshCatalog() {
        val memory: DeviceMemorySnapshot = memoryInfoProvider.snapshot()
        val downloadStates = downloader.states.value
        val loadedSlot = modelManager.state.value.loadedSlot
        val allSpecs = curatedModels + importedModels

        val cards = allSpecs.map { spec ->
            val installed = storage.isInstalled(spec)
            val partial = if (installed) 0L else storage.partialBytes(spec)
            val isLoaded = when (loadedSlot) {
                is LoadedModelSlot.Chat -> loadedSlot.spec.id == spec.id
                is LoadedModelSlot.Embedding -> loadedSlot.spec.id == spec.id
                LoadedModelSlot.None -> false
            }
            val rawState = downloadStates[spec.id] ?: DownloadState.Idle
            val effectiveState = if (rawState is DownloadState.Idle && partial > 0L) {
                DownloadState.Paused(partial, spec.sizeBytes)
            } else {
                rawState
            }
            val fit = RamFitScorer.score(
                estimatedRamMb = spec.estimatedRamMb,
                recommendedMinRamMb = spec.recommendedMinRamMb,
                memory = memory,
            )
            ModelCardUi(
                spec = spec,
                isInstalled = installed,
                partialBytes = partial,
                isLoaded = isLoaded,
                downloadState = effectiveState,
                ramFit = fit,
            )
        }
        _uiState.update { it.copy(models = cards) }
    }

    fun startOrResumeDownload(spec: ModelSpec) {
        if (downloadJobs[spec.id]?.isActive == true) return
        clearBanner()
        val job = viewModelScope.launch {
            val result = downloader.download(spec)
            when (result) {
                is DownloadState.Completed -> {
                    showBanner("${spec.displayName} verified (SHA-256 OK) and saved offline.", isError = false)
                }
                is DownloadState.Failed -> {
                    showBanner(result.message, isError = true)
                }
                else -> Unit
            }
            refreshCatalog()
        }
        downloadJobs[spec.id] = job
    }

    fun pauseDownload(spec: ModelSpec) {
        downloader.cancelOrPause(spec.id, preservePartial = true)
        downloadJobs.remove(spec.id)?.cancel()
        refreshCatalog()
    }

    fun deleteModel(spec: ModelSpec) {
        viewModelScope.launch {
            val loadedId = when (val slot = modelManager.state.value.loadedSlot) {
                is LoadedModelSlot.Chat -> slot.spec.id
                is LoadedModelSlot.Embedding -> slot.spec.id
                LoadedModelSlot.None -> null
            }
            if (loadedId == spec.id) {
                modelManager.unloadAll(dueToMemoryPressure = false)
            }
            downloader.cancelOrPause(spec.id, preservePartial = false)
            downloadJobs.remove(spec.id)?.cancel()
            storage.deleteModelFiles(spec)
            downloader.resetState(spec.id)

            if (importedModels.any { it.id == spec.id }) {
                importedModels = importedModels.filterNot { it.id == spec.id }
                preferencesStore.saveImportedModels(importedModels)
            }
            showBanner("Deleted ${spec.displayName}.", isError = false)
            refreshCatalog()
        }
    }

    fun loadModel(spec: ModelSpec) {
        clearBanner()
        viewModelScope.launch {
            val result = if (spec.role == ModelRole.CHAT) {
                preferencesStore.lastSelectedChatModelId = spec.id
                modelManager.loadChatModel(spec)
            } else {
                modelManager.loadEmbeddingModel(spec)
            }
            result.onSuccess {
                showBanner(
                    if (spec.role == ModelRole.CHAT) {
                        "Loaded ${spec.displayName}. Ready to chat offline."
                    } else {
                        "Loaded ${spec.displayName} (Chat LLM unloaded to respect single-model RAM invariant)."
                    },
                    isError = false,
                )
            }.onFailure { err ->
                showBanner(err.message ?: "Failed to load ${spec.displayName}.", isError = true)
            }
            refreshCatalog()
        }
    }

    fun unloadCurrentModel() {
        viewModelScope.launch {
            modelManager.unloadAll(dueToMemoryPressure = false)
            showBanner("Model unloaded; native memory released.", isError = false)
            refreshCatalog()
        }
    }

    fun disableStrictOffline() {
        offlinePolicy.setEnabled(false)
        clearBanner()
    }

    fun importLocalGguf(contentResolver: ContentResolver, uri: Uri, role: ModelRole) {
        viewModelScope.launch {
            _uiState.update { it.copy(isImporting = true, bannerMessage = null) }
            val displayName = queryDisplayName(contentResolver, uri) ?: "local_model.gguf"
            runCatching {
                storage.importFromUri(contentResolver, uri, displayName, role)
            }.onSuccess { imported ->
                val updated = importedModels.filterNot { it.id == imported.spec.id } + imported.spec
                importedModels = updated
                preferencesStore.saveImportedModels(updated)
                showBanner(
                    "Imported ${imported.spec.displayName} (GGUF header valid, SHA-256 computed).",
                    isError = false,
                )
            }.onFailure { err ->
                showBanner(err.message ?: "Failed to import GGUF file.", isError = true)
            }
            _uiState.update { it.copy(isImporting = false) }
            refreshCatalog()
        }
    }

    fun clearBanner() {
        _uiState.update { it.copy(bannerMessage = null, bannerIsError = false) }
    }

    private fun showBanner(message: String, isError: Boolean) {
        _uiState.update { it.copy(bannerMessage = message, bannerIsError = isError) }
    }

    private fun queryDisplayName(contentResolver: ContentResolver, uri: Uri): String? =
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            }
        }.getOrNull()

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            ModelHubViewModel(
                curatedModels = container.curatedModels,
                preferencesStore = container.preferencesStore,
                memoryInfoProvider = container.memoryInfoProvider,
                storage = container.modelStorage,
                downloader = container.modelDownloader,
                modelManager = container.modelManager,
                offlinePolicy = container.strictOfflinePolicy,
            ) as T
    }
}
