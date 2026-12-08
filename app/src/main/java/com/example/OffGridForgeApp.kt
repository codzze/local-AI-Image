package com.example

import android.app.Application
import com.example.data.local.ForgeDatabase
import com.example.data.local.ForgeRepository
import com.example.data.local.PreferencesRepository
import com.example.engine.HardwareMemoryMonitor
import com.example.engine.InferenceCoordinator
import com.example.engine.LocalDreamIpcEngine
import com.example.engine.ModelFileStorageManager
import com.example.engine.OnnxDiffusionEngine

class AppContainer(application: Application) {
    val database: ForgeDatabase = ForgeDatabase.getInstance(application)
    val repository: ForgeRepository = ForgeRepository(
        modelDao = database.localModelDao(),
        imageDao = database.generatedImageDao()
    )
    val preferencesRepository: PreferencesRepository = PreferencesRepository(application)
    val memoryMonitor: HardwareMemoryMonitor = HardwareMemoryMonitor(application)
    val storageManager: ModelFileStorageManager = ModelFileStorageManager(application)
    val onnxEngine: OnnxDiffusionEngine = OnnxDiffusionEngine(storageManager, memoryMonitor)
    val ipcEngine: LocalDreamIpcEngine = LocalDreamIpcEngine()
    val inferenceCoordinator: InferenceCoordinator = InferenceCoordinator(
        onnxEngine = onnxEngine,
        ipcEngine = ipcEngine,
        storageManager = storageManager,
        memoryMonitor = memoryMonitor,
        repository = repository
    )
}

class OffGridForgeApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::container.isInitialized) {
            container.memoryMonitor.onTrimMemory(level)
        }
    }
}
