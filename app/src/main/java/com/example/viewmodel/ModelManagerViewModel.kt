package com.example.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.data.local.AppPreferences
import com.example.data.local.CatalogDownloadMode
import com.example.data.local.CatalogModelSpec
import com.example.data.local.CompatibilityAssessment
import com.example.data.local.CompatibilityTier
import com.example.data.local.ForgeRepository
import com.example.data.local.ImageModelCatalog
import com.example.data.local.LocalModelEntity
import com.example.data.local.PreferencesRepository
import com.example.engine.HardwareMemoryMonitor
import com.example.engine.HardwareSnapshot
import com.example.engine.ModelFileStorageManager
import com.example.engine.OnnxDiffusionEngine
import com.example.engine.RemoteRepoFile
import com.example.engine.TransferProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

sealed interface TransferUiState {
    data object Idle : TransferUiState
    data class InProgress(val progress: TransferProgress) : TransferUiState
}

data class EvaluatedCatalogModel(
    val spec: CatalogModelSpec,
    val compatibility: CompatibilityAssessment
)

sealed interface VariantPickerState {
    data object Closed : VariantPickerState
    data class Loading(val spec: CatalogModelSpec) : VariantPickerState
    data class Ready(val spec: CatalogModelSpec, val files: List<RemoteRepoFile>) : VariantPickerState
    data class Error(val spec: CatalogModelSpec, val message: String) : VariantPickerState
}

class ModelManagerViewModel(
    private val repository: ForgeRepository,
    private val preferencesRepository: PreferencesRepository,
    private val storageManager: ModelFileStorageManager,
    private val onnxEngine: OnnxDiffusionEngine,
    private val memoryMonitor: HardwareMemoryMonitor
) : ViewModel() {

    val models: StateFlow<List<LocalModelEntity>> = repository.allModels.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val preferences: StateFlow<AppPreferences> = preferencesRepository.preferencesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AppPreferences()
    )

    val hardware: StateFlow<HardwareSnapshot> = memoryMonitor.snapshot

    val catalogModels: StateFlow<List<EvaluatedCatalogModel>> = memoryMonitor.snapshot
        .map { hw ->
            ImageModelCatalog.entries
                .map { spec ->
                    EvaluatedCatalogModel(
                        spec = spec,
                        compatibility = ImageModelCatalog.evaluateCompatibility(spec, hw)
                    )
                }
                .sortedBy {
                    when (it.compatibility.tier) {
                        CompatibilityTier.RECOMMENDED -> 0
                        CompatibilityTier.COMPATIBLE -> 1
                        CompatibilityTier.LIMITED -> 2
                    }
                }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = ImageModelCatalog.entries.map { spec ->
                EvaluatedCatalogModel(
                    spec = spec,
                    compatibility = ImageModelCatalog.evaluateCompatibility(spec, memoryMonitor.snapshot.value)
                )
            }
        )

    private val _transferState = MutableStateFlow<TransferUiState>(TransferUiState.Idle)
    val transferState: StateFlow<TransferUiState> = _transferState.asStateFlow()

    private val _variantPickerState = MutableStateFlow<VariantPickerState>(VariantPickerState.Closed)
    val variantPickerState: StateFlow<VariantPickerState> = _variantPickerState.asStateFlow()

    private val _storageBytes = MutableStateFlow(0L)
    val storageBytes: StateFlow<Long> = _storageBytes.asStateFlow()

    private val _feedback = MutableStateFlow<String?>(null)
    val feedback: StateFlow<String?> = _feedback.asStateFlow()

    private var transferJob: Job? = null

    init {
        refreshDiskUsage()
    }

    fun dismissFeedback() { _feedback.value = null }
    fun closeVariantPicker() { _variantPickerState.value = VariantPickerState.Closed }

    fun unlockAirGapForDownloads() {
        viewModelScope.launch {
            preferencesRepository.setAirGapLock(false)
            _feedback.value = "Downloads unlocked. Re-enable Air-Gap Lock anytime after fetching weights."
        }
    }

    fun refreshDiskUsage() {
        memoryMonitor.refresh()
        viewModelScope.launch {
            _storageBytes.value = storageManager.calculateModelsStorageBytes()
        }
    }

    fun onCatalogModelDownloadClick(spec: CatalogModelSpec) {
        if (_transferState.value is TransferUiState.InProgress) return
        if (preferences.value.airGapLockEnabled) {
            _feedback.value = "Air-Gap Lock is ON. Tap 'Unlock' above to download weights from Hugging Face."
            return
        }
        when (spec.downloadMode) {
            CatalogDownloadMode.ONNX_PIPELINE_REPO -> startOnnxPipelineDownload(spec)
            CatalogDownloadMode.VARIANT_ARCHIVE_REPO -> fetchRepoVariants(spec)
        }
    }

    private fun startOnnxPipelineDownload(spec: CatalogModelSpec) {
        transferJob = viewModelScope.launch {
            try {
                val model = storageManager.downloadHuggingFaceOnnxPipeline(
                    displayName = spec.name,
                    repoId = spec.repoId,
                    revision = spec.revision,
                    airGapLockEnabled = preferences.value.airGapLockEnabled
                ) { progress ->
                    _transferState.value = TransferUiState.InProgress(progress)
                }
                repository.registerModel(model)
                _feedback.value = "Downloaded '${model.displayName}' ready for offline ONNX inference."
            } catch (_: CancellationException) {
                _feedback.value = "Download cancelled and partial files removed."
            } catch (t: Throwable) {
                _feedback.value = "Download failed: ${t.message}"
            } finally {
                _transferState.value = TransferUiState.Idle
                refreshDiskUsage()
            }
        }
    }

    private fun fetchRepoVariants(spec: CatalogModelSpec) {
        _variantPickerState.value = VariantPickerState.Loading(spec)
        viewModelScope.launch {
            runCatching {
                val files = storageManager.listHuggingFaceRepoFiles(
                    repoId = spec.repoId,
                    revision = spec.revision,
                    airGapLockEnabled = preferences.value.airGapLockEnabled
                )
                files.filter { f ->
                    val lower = f.path.lowercase(Locale.US)
                    lower.endsWith(".zip") || lower.endsWith(".gguf") || lower.endsWith(".onnx") || lower.endsWith(".safetensors")
                }.sortedBy { it.sizeBytes }
            }.onSuccess { downloadable ->
                if (downloadable.isEmpty()) {
                    _variantPickerState.value = VariantPickerState.Error(
                        spec,
                        "No .zip or .gguf weight archives found in ${spec.repoId}."
                    )
                } else {
                    _variantPickerState.value = VariantPickerState.Ready(spec, downloadable)
                }
            }.onFailure { err ->
                _variantPickerState.value = VariantPickerState.Error(
                    spec,
                    err.message ?: "Failed to query Hugging Face repository."
                )
            }
        }
    }

    fun downloadSelectedVariant(spec: CatalogModelSpec, file: RemoteRepoFile) {
        _variantPickerState.value = VariantPickerState.Closed
        val cleanName = "${spec.name.substringBefore(" (")} • ${file.fileName.substringBeforeLast('.')}"
        downloadFromUrl(file.downloadUrl, cleanName)
    }

    fun importDirectory(treeUri: Uri) {
        if (_transferState.value is TransferUiState.InProgress) return
        transferJob = viewModelScope.launch {
            try {
                val model = storageManager.importFromDirectoryUri(treeUri) { progress ->
                    _transferState.value = TransferUiState.InProgress(progress)
                }
                repository.registerModel(model)
                _feedback.value = "Imported '${model.displayName}' into sandboxed storage."
            } catch (_: CancellationException) {
                _feedback.value = "Import cancelled and partial files removed."
            } catch (t: Throwable) {
                _feedback.value = "Import failed: ${t.message}"
            } finally {
                _transferState.value = TransferUiState.Idle
                refreshDiskUsage()
            }
        }
    }

    fun importFile(fileUri: Uri) {
        if (_transferState.value is TransferUiState.InProgress) return
        transferJob = viewModelScope.launch {
            try {
                val model = storageManager.importFromFileUri(fileUri) { progress ->
                    _transferState.value = TransferUiState.InProgress(progress)
                }
                repository.registerModel(model)
                _feedback.value = "Imported '${model.displayName}' into sandboxed storage."
            } catch (_: CancellationException) {
                _feedback.value = "Import cancelled and partial files removed."
            } catch (t: Throwable) {
                _feedback.value = "Import failed: ${t.message}"
            } finally {
                _transferState.value = TransferUiState.Idle
                refreshDiskUsage()
            }
        }
    }

    fun downloadFromUrl(url: String, customName: String?) {
        if (_transferState.value is TransferUiState.InProgress) return
        val airGap = preferences.value.airGapLockEnabled
        transferJob = viewModelScope.launch {
            try {
                val model = storageManager.downloadFromUrl(
                    url = url,
                    customName = customName,
                    airGapLockEnabled = airGap
                ) { progress ->
                    _transferState.value = TransferUiState.InProgress(progress)
                }
                repository.registerModel(model)
                _feedback.value = "Downloaded & verified '${model.displayName}'."
            } catch (_: CancellationException) {
                _feedback.value = "Download cancelled and temporary data wiped."
            } catch (t: Throwable) {
                _feedback.value = t.message ?: "Download failed."
            } finally {
                _transferState.value = TransferUiState.Idle
                refreshDiskUsage()
            }
        }
    }

    fun cancelTransfer() {
        transferJob?.cancel()
        transferJob = null
        _transferState.value = TransferUiState.Idle
    }

    fun activateModel(model: LocalModelEntity) {
        viewModelScope.launch {
            onnxEngine.evictActiveSession()
            repository.setActiveModel(model.id)
            _feedback.value = "Activated '${model.displayName}'."
        }
    }

    fun verifyIntegrity(model: LocalModelEntity) {
        viewModelScope.launch {
            val dir = File(model.directoryPath)
            if (!dir.exists()) {
                _feedback.value = "Weight folder missing on disk for '${model.displayName}'."
                return@launch
            }
            val (sha, size) = storageManager.computeDirectorySha256(dir)
            val matched = sha.equals(model.sha256, ignoreCase = true)
            repository.updateModelIntegrity(model.id, sha, size)
            _feedback.value = if (matched) {
                "SHA-256 verified OK (${sha.take(12)}…)"
            } else {
                "Checksum refreshed (${sha.take(12)}…) — files changed on disk."
            }
            refreshDiskUsage()
        }
    }

    fun evictFromRam() {
        onnxEngine.evictActiveSession()
        memoryMonitor.forceReleaseHeapHint()
        _feedback.value = "Evicted active ONNX sessions from RAM."
    }

    fun shredModel(model: LocalModelEntity) {
        viewModelScope.launch {
            if (model.isActive) {
                onnxEngine.evictActiveSession()
            }
            storageManager.deleteModelFiles(model.directoryPath)
            repository.removeModelRecord(model.id)
            _feedback.value = "Permanently shredded '${model.displayName}'."
            refreshDiskUsage()
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ModelManagerViewModel(
                repository = container.repository,
                preferencesRepository = container.preferencesRepository,
                storageManager = container.storageManager,
                onnxEngine = container.onnxEngine,
                memoryMonitor = container.memoryMonitor
            ) as T
        }
    }
}
