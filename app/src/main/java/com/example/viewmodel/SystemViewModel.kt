package com.example.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.data.local.AppPreferences
import com.example.data.local.EngineType
import com.example.data.local.ForgeRepository
import com.example.data.local.PreferencesRepository
import com.example.engine.HardwareMemoryMonitor
import com.example.engine.HardwareSnapshot
import com.example.engine.InferenceCoordinator
import com.example.engine.LoopbackHealthStatus
import com.example.engine.ModelFileStorageManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SystemViewModel(
    private val preferencesRepository: PreferencesRepository,
    private val repository: ForgeRepository,
    private val memoryMonitor: HardwareMemoryMonitor,
    private val storageManager: ModelFileStorageManager,
    private val coordinator: InferenceCoordinator
) : ViewModel() {

    val preferences: StateFlow<AppPreferences> = preferencesRepository.preferencesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AppPreferences()
    )

    val hardware: StateFlow<HardwareSnapshot> = memoryMonitor.snapshot

    private val _loopbackHealth = MutableStateFlow<LoopbackHealthStatus?>(null)
    val loopbackHealth: StateFlow<LoopbackHealthStatus?> = _loopbackHealth.asStateFlow()

    private val _isProbingLoopback = MutableStateFlow(false)
    val isProbingLoopback: StateFlow<Boolean> = _isProbingLoopback.asStateFlow()

    private val _modelsStorageBytes = MutableStateFlow(0L)
    val modelsStorageBytes: StateFlow<Long> = _modelsStorageBytes.asStateFlow()

    private val _vaultStorageBytes = MutableStateFlow(0L)
    val vaultStorageBytes: StateFlow<Long> = _vaultStorageBytes.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    init {
        refreshTelemetry()
    }

    fun dismissNotice() { _notice.value = null }

    fun refreshTelemetry() {
        memoryMonitor.refresh()
        viewModelScope.launch {
            _modelsStorageBytes.value = storageManager.calculateModelsStorageBytes()
            _vaultStorageBytes.value = storageManager.calculateVaultStorageBytes()
        }
    }

    fun setAirGapLock(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAirGapLock(enabled) }
    }

    fun setAggressiveMemoryUnload(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAggressiveMemoryUnload(enabled) }
    }

    fun setUseNnapiDelegate(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setUseNnapiDelegate(enabled) }
    }

    fun setCpuThreadCount(threads: Int) {
        viewModelScope.launch { preferencesRepository.setCpuThreadCount(threads) }
    }

    fun setActiveBackend(backend: EngineType) {
        viewModelScope.launch { preferencesRepository.setActiveBackend(backend) }
    }

    fun setUseDarkTheme(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setUseDarkTheme(enabled) }
    }

    fun saveLoopbackEndpoint(host: String, portText: String) {
        val port = portText.toIntOrNull()
        if (port == null || port !in 1024..65535) {
            _notice.value = "Port must be between 1024 and 65535."
            return
        }
        viewModelScope.launch {
            preferencesRepository.setLoopbackEndpoint(host, port)
            _notice.value = "Updated local IPC target to http://${host.trim()}:$port"
        }
    }

    fun testLoopbackHealth() {
        if (_isProbingLoopback.value) return
        viewModelScope.launch {
            _isProbingLoopback.value = true
            _loopbackHealth.value = coordinator.checkLoopbackHealth(preferences.value)
            _isProbingLoopback.value = false
        }
    }

    fun forceEvictMemory() {
        coordinator.abortAll()
        memoryMonitor.forceReleaseHeapHint()
        _notice.value = "Released native sessions and refreshed RAM stats."
    }

    fun wipeVaultAndCache() {
        viewModelScope.launch {
            storageManager.wipeAllVaultFiles()
            repository.clearAllImageRecords()
            refreshTelemetry()
            _notice.value = "Vault images and temporary caches permanently wiped."
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SystemViewModel(
                preferencesRepository = container.preferencesRepository,
                repository = container.repository,
                memoryMonitor = container.memoryMonitor,
                storageManager = container.storageManager,
                coordinator = container.inferenceCoordinator
            ) as T
        }
    }
}
