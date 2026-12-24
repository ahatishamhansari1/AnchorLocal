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
            }
        }
    }
}
