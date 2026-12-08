package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [LocalModelEntity::class, GeneratedImageEntity::class],
    version = 1,
    exportSchema = false
)
abstract class ForgeDatabase : RoomDatabase() {
    abstract fun localModelDao(): LocalModelDao
    abstract fun generatedImageDao(): GeneratedImageDao

    companion object {
        @Volatile
        private var instance: ForgeDatabase? = null

        fun getInstance(context: Context): ForgeDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    ForgeDatabase::class.java,
                    "offgrid_forge_local.db"
                ).build().also { instance = it }
            }
        }
    }
}
