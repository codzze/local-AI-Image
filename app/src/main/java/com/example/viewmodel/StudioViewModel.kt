package com.example.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.data.local.AppPreferences
import com.example.data.local.EngineType
import com.example.data.local.ForgeRepository
import com.example.data.local.GeneratedImageEntity
import com.example.data.local.LocalModelEntity
import com.example.data.local.PreferencesRepository
import com.example.data.local.SchedulerType
import com.example.engine.GenerationRequest
import com.example.engine.HardwareMemoryMonitor
import com.example.engine.HardwareSnapshot
import com.example.engine.InferenceCoordinator
import com.example.engine.InferenceProgress
import com.example.engine.ModelFileStorageManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.random.Random

sealed interface GenerationUiState {
    data object Idle : GenerationUiState
    data class Running(
        val progress: InferenceProgress,
        val elapsedMs: Long
    ) : GenerationUiState
    data class Completed(val image: GeneratedImageEntity) : GenerationUiState
    data class Error(
        val message: String,
        val suggestLowRam: Boolean = false
    ) : GenerationUiState
}

data class StudioParamsState(
    val prompt: String = "",
    val negativePrompt: String = "",
    val steps: Int = 12,
    val cfgScale: Float = 7.0f,
    val seed: Long = Random.nextLong(1L, 4_294_967_295L),
    val seedLocked: Boolean = false,
    val width: Int = 512,
    val height: Int = 512,
    val scheduler: SchedulerType = SchedulerType.EULER,
    val paramsExpanded: Boolean = false
)

class StudioViewModel(
    private val repository: ForgeRepository,
    private val preferencesRepository: PreferencesRepository,
    private val memoryMonitor: HardwareMemoryMonitor,
    private val storageManager: ModelFileStorageManager,
    private val coordinator: InferenceCoordinator
) : ViewModel() {

    val activeModel: StateFlow<LocalModelEntity?> = repository.activeModel.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = null
    )

    val preferences: StateFlow<AppPreferences> = preferencesRepository.preferencesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AppPreferences()
    )

    val hardware: StateFlow<HardwareSnapshot> = memoryMonitor.snapshot

    private val _params = MutableStateFlow(StudioParamsState())
    val params: StateFlow<StudioParamsState> = _params.asStateFlow()

    private val _generationState = MutableStateFlow<GenerationUiState>(GenerationUiState.Idle)
    val generationState: StateFlow<GenerationUiState> = _generationState.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private var activeJob: Job? = null
    private var timerJob: Job? = null

    init {
        val rec = memoryMonitor.refresh().recommendedMaxResolution
        _params.update { it.copy(width = rec, height = rec) }
    }

    fun updatePrompt(value: String) = _params.update { it.copy(prompt = value) }
    fun updateNegativePrompt(value: String) = _params.update { it.copy(negativePrompt = value) }
    fun updateSteps(value: Int) = _params.update { it.copy(steps = value.coerceIn(1, 50)) }
    fun updateCfgScale(value: Float) = _params.update { it.copy(cfgScale = value.coerceIn(1.0f, 15.0f)) }
    fun updateSeedText(raw: String) {
        val parsed = raw.filter { it.isDigit() }.take(10).toLongOrNull()
        if (parsed != null) {
            _params.update { it.copy(seed = parsed, seedLocked = true) }
        }
    }
    fun toggleSeedLock() = _params.update { it.copy(seedLocked = !it.seedLocked) }
    fun randomizeSeed() = _params.update {
        it.copy(seed = Random.nextLong(1L, 4_294_967_295L))
    }
    fun updateResolution(width: Int, height: Int) = _params.update {
        it.copy(width = width, height = height)
    }
    fun updateScheduler(scheduler: SchedulerType) = _params.update { it.copy(scheduler = scheduler) }
    fun toggleParamsExpanded() = _params.update { it.copy(paramsExpanded = !it.paramsExpanded) }
    fun switchBackend(backend: EngineType) {
        viewModelScope.launch { preferencesRepository.setActiveBackend(backend) }
    }
    fun dismissBanner() { _statusBanner.value = null }

    fun applyLowRamPreset() {
        _params.update {
            it.copy(width = 256, height = 256, steps = 8, scheduler = SchedulerType.EULER)
        }
        _statusBanner.value = "Applied Low-RAM 256×256 • 8-step preset."
    }

    fun loadRecipeFromVault(entity: GeneratedImageEntity) {
        _params.update {
            it.copy(
                prompt = entity.prompt,
                negativePrompt = entity.negativePrompt,
                steps = entity.steps,
                cfgScale = entity.cfgScale,
                seed = entity.seed,
                seedLocked = true,
                width = entity.width,
                height = entity.height,
                scheduler = SchedulerType.fromId(entity.scheduler),
                paramsExpanded = true
            )
        }
        _statusBanner.value = "Loaded recipe (Seed ${entity.seed}) into Studio."
    }

    fun forge() {
        val current = _params.value
        if (current.prompt.isBlank()) {
            _statusBanner.value = "Enter a prompt before forging."
            return
        }
        if (_generationState.value is GenerationUiState.Running) return

        val effectiveSeed = if (current.seedLocked) {
            current.seed
        } else {
            Random.nextLong(1L, 4_294_967_295L).also { next ->
                _params.update { it.copy(seed = next) }
            }
        }

        val req = GenerationRequest(
            prompt = current.prompt.trim(),
            negativePrompt = current.negativePrompt.trim(),
            width = current.width,
            height = current.height,
            steps = current.steps,
            cfgScale = current.cfgScale,
            seed = effectiveSeed,
            scheduler = current.scheduler
        )

        val startTime = System.currentTimeMillis()
        _generationState.value = GenerationUiState.Running(
            progress = InferenceProgress("Initializing", 0, req.steps, "Preparing local runtime…"),
            elapsedMs = 0L
        )

        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (isActive) {
                delay(250L)
                val state = _generationState.value
                if (state is GenerationUiState.Running) {
                    _generationState.value = state.copy(
                        elapsedMs = System.currentTimeMillis() - startTime
                    )
                }
            }
        }

        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            try {
                val result = coordinator.forgeImage(
                    request = req,
                    activeModel = activeModel.value,
                    prefs = preferences.value,
                    onProgress = { progress ->
                        _generationState.value = GenerationUiState.Running(
                            progress = progress,
                            elapsedMs = System.currentTimeMillis() - startTime
                        )
                    }
                )
                timerJob?.cancel()
                _generationState.value = GenerationUiState.Completed(result)
                _statusBanner.value = "Saved privately to Vault (${result.inferenceTimeMs / 1000.0}s)."
            } catch (_: CancellationException) {
                timerJob?.cancel()
                _generationState.value = GenerationUiState.Idle
                _statusBanner.value = "Generation aborted and native RAM released."
            } catch (oom: OutOfMemoryError) {
                timerJob?.cancel()
                memoryMonitor.forceReleaseHeapHint()
                _generationState.value = GenerationUiState.Error(
                    message = "Device memory exhausted during diffusion. Enable Aggressive Stage RAM Eviction or switch to 256×256.",
                    suggestLowRam = true
                )
            } catch (t: Throwable) {
                timerJob?.cancel()
                _generationState.value = GenerationUiState.Error(
                    message = t.message ?: "Local inference failed.",
                    suggestLowRam = t.message?.contains("memory", ignoreCase = true) == true
                )
            }
        }
    }

    fun abort() {
        coordinator.abortAll()
        activeJob?.cancel()
        timerJob?.cancel()
        memoryMonitor.forceReleaseHeapHint()
        _generationState.value = GenerationUiState.Idle
    }

    fun exportCompletedToPhotos() {
        val state = _generationState.value as? GenerationUiState.Completed ?: return
        viewModelScope.launch {
            runCatching {
                storageManager.exportImageToPhotos(
                    filePath = state.image.filePath,
                    displayName = "offgrid_${state.image.seed}"
                )
            }.onSuccess {
                _statusBanner.value = "Exported copy to Pictures/OffGridForge."
            }.onFailure { err ->
                _statusBanner.value = "Export failed: ${err.message}"
            }
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return StudioViewModel(
                repository = container.repository,
                preferencesRepository = container.preferencesRepository,
                memoryMonitor = container.memoryMonitor,
                storageManager = container.storageManager,
                coordinator = container.inferenceCoordinator
            ) as T
        }
    }
}
