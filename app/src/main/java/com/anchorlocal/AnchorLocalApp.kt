package com.anchorlocal

import android.app.Application
import com.anchorlocal.data.AndroidMemoryInfoProvider
import com.anchorlocal.data.MemoryInfoProvider
import com.anchorlocal.data.PreferencesStore
import com.anchorlocal.llm.LlamatikEngine
import com.anchorlocal.llm.ModelCatalogLoader
import com.anchorlocal.llm.ModelDownloader
import com.anchorlocal.llm.ModelManager
import com.anchorlocal.llm.ModelSpec
import com.anchorlocal.llm.ModelStorage
import com.anchorlocal.llm.StrictOfflinePolicy
import com.anchorlocal.voice.Media3TtsPlayer
import com.anchorlocal.voice.SherpaKokoroTtsEngine
import com.anchorlocal.voice.SherpaSttEngine
import com.anchorlocal.voice.SherpaVadEngine
import com.anchorlocal.voice.VoiceController
import com.anchorlocal.voice.VoiceModelPaths
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Simple manual DI container inside the single `:app` module.
 */
class AppContainer(app: Application) {
    val preferencesStore = PreferencesStore(app)
    val memoryInfoProvider: MemoryInfoProvider = AndroidMemoryInfoProvider(app)
    val strictOfflinePolicy = StrictOfflinePolicy(
        initialEnabled = preferencesStore.strictOfflineMode,
        onPersist = { preferencesStore.strictOfflineMode = it },
    )
    val modelStorage = ModelStorage(File(app.filesDir, AppConfig.MODELS_DIR_NAME))
    val okHttpClient = ModelDownloader.createOkHttpClient(strictOfflinePolicy)
    val modelDownloader = ModelDownloader(
        storage = modelStorage,
        okHttpClient = okHttpClient,
        offlinePolicy = strictOfflinePolicy,
    )
    val curatedModels: List<ModelSpec> = ModelCatalogLoader.loadFromAssets(app)
    val modelManager: ModelManager = ModelManager.getInstance(
        engine = LlamatikEngine(),
        storage = modelStorage,
    )
    val voiceModelPaths = VoiceModelPaths(File(app.filesDir, "voice_models"))
    val voiceController = VoiceController(
        paths = voiceModelPaths,
        vadEngine = SherpaVadEngine(voiceModelPaths),
        sttEngine = SherpaSttEngine(voiceModelPaths),
        ttsEngine = SherpaKokoroTtsEngine(voiceModelPaths),
        audioPlayer = Media3TtsPlayer(app),
        ttsCacheDir = File(app.cacheDir, "tts_chunks"),
    )
}

class AnchorLocalApp : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::container.isInitialized) {
            appScope.launch {
                container.modelManager.onTrimMemory(level)
                if (ModelManager.shouldUnloadForTrimLevel(level)) {
                    container.voiceController.releaseNativeEngines()
                }
            }
        }
    }
}
