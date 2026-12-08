package com.example.data.local

import kotlinx.coroutines.flow.Flow

class ForgeRepository(
    private val modelDao: LocalModelDao,
    private val imageDao: GeneratedImageDao
) {
    val allModels: Flow<List<LocalModelEntity>> = modelDao.observeAllModels()
    val activeModel: Flow<LocalModelEntity?> = modelDao.observeActiveModel()
    val allImages: Flow<List<GeneratedImageEntity>> = imageDao.observeAllImages()

    suspend fun getActiveModel(): LocalModelEntity? = modelDao.getActiveModel()

    suspend fun getModelById(id: String): LocalModelEntity? = modelDao.getById(id)

    suspend fun registerModel(model: LocalModelEntity) {
        val hasExistingActive = modelDao.getActiveModel() != null
        val toInsert = if (!hasExistingActive) model.copy(isActive = true) else model
        modelDao.insertModel(toInsert)
    }

    suspend fun setActiveModel(id: String) = modelDao.setActiveModel(id)

    suspend fun updateModelIntegrity(id: String, sha256: String, sizeBytes: Long) =
        modelDao.updateIntegrity(id, sha256, sizeBytes)

    suspend fun removeModelRecord(id: String) = modelDao.deleteById(id)

    suspend fun saveGeneratedImage(image: GeneratedImageEntity) = imageDao.insertImage(image)

    suspend fun removeImageRecord(id: String) = imageDao.deleteById(id)

    suspend fun clearAllImageRecords() = imageDao.deleteAll()
}
