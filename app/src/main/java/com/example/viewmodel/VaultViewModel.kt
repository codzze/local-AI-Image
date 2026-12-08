package com.example.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.data.local.ForgeRepository
import com.example.data.local.GeneratedImageEntity
import com.example.engine.ModelFileStorageManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class VaultViewModel(
    private val repository: ForgeRepository,
    private val storageManager: ModelFileStorageManager
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    val filteredImages: StateFlow<List<GeneratedImageEntity>> = combine(
        repository.allImages,
        _searchQuery
    ) { images, query ->
        val q = query.trim()
        if (q.isEmpty()) {
            images
        } else {
            images.filter {
                it.prompt.contains(q, ignoreCase = true) ||
                    it.modelName.contains(q, ignoreCase = true) ||
                    it.seed.toString().contains(q)
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val _selectedImage = MutableStateFlow<GeneratedImageEntity?>(null)
    val selectedImage: StateFlow<GeneratedImageEntity?> = _selectedImage.asStateFlow()

    private val _feedback = MutableStateFlow<String?>(null)
    val feedback: StateFlow<String?> = _feedback.asStateFlow()

    fun updateSearch(query: String) { _searchQuery.value = query }
    fun selectImage(image: GeneratedImageEntity?) { _selectedImage.value = image }
    fun dismissFeedback() { _feedback.value = null }

    fun exportToPhotos(image: GeneratedImageEntity) {
        viewModelScope.launch {
            runCatching {
                storageManager.exportImageToPhotos(
                    filePath = image.filePath,
                    displayName = "offgrid_${image.seed}"
                )
            }.onSuccess {
                _feedback.value = "Exported to Pictures/OffGridForge."
            }.onFailure { err ->
                _feedback.value = "Export failed: ${err.message}"
            }
        }
    }

    fun deleteImage(image: GeneratedImageEntity) {
        viewModelScope.launch {
            storageManager.deleteVaultFile(image.filePath)
            repository.removeImageRecord(image.id)
            if (_selectedImage.value?.id == image.id) {
                _selectedImage.value = null
            }
            _feedback.value = "Image shredded from private Vault."
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return VaultViewModel(
                repository = container.repository,
                storageManager = container.storageManager
            ) as T
        }
    }
}
