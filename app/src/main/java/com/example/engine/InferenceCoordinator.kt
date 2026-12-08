package com.example.engine

import com.example.data.local.AppPreferences
import com.example.data.local.EngineType
import com.example.data.local.ForgeRepository
import com.example.data.local.GeneratedImageEntity
import com.example.data.local.LocalModelEntity
import java.util.UUID

class InferenceCoordinator(
    private val onnxEngine: OnnxDiffusionEngine,
    private val ipcEngine: LocalDreamIpcEngine,
    private val storageManager: ModelFileStorageManager,
    private val memoryMonitor: HardwareMemoryMonitor,
    private val repository: ForgeRepository
) {
    fun abortAll() {
        onnxEngine.evictActiveSession()
        ipcEngine.abortActiveRequest()
    }

    suspend fun checkLoopbackHealth(prefs: AppPreferences): LoopbackHealthStatus =
        ipcEngine.checkHealth(prefs)

    suspend fun forgeImage(
        request: GenerationRequest,
        activeModel: LocalModelEntity?,
        prefs: AppPreferences,
        onProgress: (InferenceProgress) -> Unit
    ): GeneratedImageEntity {
        val startMs = System.currentTimeMillis()
        var peakRamMb = memoryMonitor.refresh().usedRamMb

        val wrappedProgress: (InferenceProgress) -> Unit = { progress ->
            val currentUsed = memoryMonitor.refresh().usedRamMb
            if (currentUsed > peakRamMb) peakRamMb = currentUsed
            onProgress(progress)
        }

        val effectiveBackend = prefs.activeBackend
        val bitmap = when (effectiveBackend) {
            EngineType.ONNX_LOCAL -> {
                val model = activeModel
                    ?: throw IllegalStateException(
                        "No local ONNX model active. Import weights in Models or switch to OGAM Loopback IPC."
                    )
                onnxEngine.generate(model, request, prefs, wrappedProgress)
            }
            EngineType.LOCAL_DREAM_IPC -> {
                ipcEngine.generate(
                    request = request,
                    modelId = activeModel?.displayName,
                    prefs = prefs,
                    onProgress = wrappedProgress
                )
            }
        }

        val elapsedMs = System.currentTimeMillis() - startMs
        val imageId = UUID.randomUUID().toString()
        val savedFile = storageManager.saveBitmapToVault(bitmap, imageId)
        bitmap.recycle()

        val entity = GeneratedImageEntity(
            id = imageId,
            filePath = savedFile.absolutePath,
            prompt = request.prompt,
            negativePrompt = request.negativePrompt,
            modelName = activeModel?.displayName ?: effectiveBackend.label,
            engineType = effectiveBackend.name,
            seed = request.seed,
            steps = request.steps,
            cfgScale = request.cfgScale,
            scheduler = request.scheduler.id,
            width = request.width,
            height = request.height,
            inferenceTimeMs = elapsedMs,
            peakRamMb = peakRamMb
        )
        repository.saveGeneratedImage(entity)
        return entity
    }
}
