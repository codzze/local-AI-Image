package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface LocalModelDao {
    @Query("SELECT * FROM local_models ORDER BY isActive DESC, addedAtEpochMs DESC")
    fun observeAllModels(): Flow<List<LocalModelEntity>>

    @Query("SELECT * FROM local_models WHERE isActive = 1 LIMIT 1")
    fun observeActiveModel(): Flow<LocalModelEntity?>

    @Query("SELECT * FROM local_models WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): LocalModelEntity?

    @Query("SELECT * FROM local_models WHERE isActive = 1 LIMIT 1")
    suspend fun getActiveModel(): LocalModelEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertModel(model: LocalModelEntity)

    @Query("UPDATE local_models SET isActive = 0")
    suspend fun clearAllActive()

    @Query("UPDATE local_models SET isActive = 1 WHERE id = :id")
    suspend fun markActive(id: String)

    @Transaction
    suspend fun setActiveModel(id: String) {
        clearAllActive()
        markActive(id)
    }

    @Query("UPDATE local_models SET sha256 = :sha256, sizeBytes = :sizeBytes WHERE id = :id")
    suspend fun updateIntegrity(id: String, sha256: String, sizeBytes: Long)

    @Query("DELETE FROM local_models WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface GeneratedImageDao {
    @Query("SELECT * FROM generated_images ORDER BY createdAtEpochMs DESC")
    fun observeAllImages(): Flow<List<GeneratedImageEntity>>

    @Query("SELECT * FROM generated_images WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): GeneratedImageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertImage(image: GeneratedImageEntity)

    @Query("DELETE FROM generated_images WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM generated_images")
    suspend fun deleteAll()
}
