package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.forgeDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "offgrid_forge_prefs"
)

data class AppPreferences(
    val airGapLockEnabled: Boolean = false,
    val aggressiveMemoryUnload: Boolean = true,
    val useNnapiDelegate: Boolean = true,
    val cpuThreadCount: Int = defaultCpuThreadBudget(),
    val activeBackend: EngineType = EngineType.ONNX_LOCAL,
    val loopbackHost: String = "127.0.0.1",
    val loopbackPort: Int = 7878,
    val useDarkTheme: Boolean = false
) {
    val loopbackBaseUrl: String
        get() = "http://$loopbackHost:$loopbackPort"

    companion object {
        fun defaultCpuThreadBudget(): Int {
            val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(2)
            return (cores / 2).coerceIn(2, 6)
        }
    }
}

class PreferencesRepository(private val context: Context) {
    private object Keys {
        val AIR_GAP_LOCK = booleanPreferencesKey("air_gap_lock_enabled")
        val AGGRESSIVE_UNLOAD = booleanPreferencesKey("aggressive_memory_unload")
        val USE_NNAPI = booleanPreferencesKey("use_nnapi_delegate")
        val CPU_THREADS = intPreferencesKey("cpu_thread_count")
        val ACTIVE_BACKEND = stringPreferencesKey("active_backend")
        val LOOPBACK_HOST = stringPreferencesKey("loopback_host")
        val LOOPBACK_PORT = intPreferencesKey("loopback_port")
        val USE_DARK_THEME = booleanPreferencesKey("use_dark_theme")
    }

    val preferencesFlow: Flow<AppPreferences> = context.forgeDataStore.data.map { prefs ->
        val backendName = prefs[Keys.ACTIVE_BACKEND] ?: EngineType.ONNX_LOCAL.name
        val backend = runCatching { EngineType.valueOf(backendName) }
            .getOrDefault(EngineType.ONNX_LOCAL)
        AppPreferences(
            airGapLockEnabled = prefs[Keys.AIR_GAP_LOCK] ?: false,
            aggressiveMemoryUnload = prefs[Keys.AGGRESSIVE_UNLOAD] ?: true,
            useNnapiDelegate = prefs[Keys.USE_NNAPI] ?: true,
            cpuThreadCount = prefs[Keys.CPU_THREADS] ?: AppPreferences.defaultCpuThreadBudget(),
            activeBackend = backend,
            loopbackHost = prefs[Keys.LOOPBACK_HOST] ?: "127.0.0.1",
            loopbackPort = prefs[Keys.LOOPBACK_PORT] ?: 7878,
            useDarkTheme = prefs[Keys.USE_DARK_THEME] ?: false
        )
    }

    suspend fun setAirGapLock(enabled: Boolean) {
        context.forgeDataStore.edit { it[Keys.AIR_GAP_LOCK] = enabled }
    }

    suspend fun setAggressiveMemoryUnload(enabled: Boolean) {
        context.forgeDataStore.edit { it[Keys.AGGRESSIVE_UNLOAD] = enabled }
    }

    suspend fun setUseNnapiDelegate(enabled: Boolean) {
        context.forgeDataStore.edit { it[Keys.USE_NNAPI] = enabled }
    }

    suspend fun setCpuThreadCount(threads: Int) {
        context.forgeDataStore.edit { it[Keys.CPU_THREADS] = threads.coerceIn(1, 12) }
    }

    suspend fun setActiveBackend(backend: EngineType) {
        context.forgeDataStore.edit { it[Keys.ACTIVE_BACKEND] = backend.name }
    }

    suspend fun setLoopbackEndpoint(host: String, port: Int) {
        val sanitizedHost = host.trim().ifEmpty { "127.0.0.1" }
        val safePort = port.coerceIn(1024, 65535)
        context.forgeDataStore.edit {
            it[Keys.LOOPBACK_HOST] = sanitizedHost
            it[Keys.LOOPBACK_PORT] = safePort
        }
    }

    suspend fun setUseDarkTheme(enabled: Boolean) {
        context.forgeDataStore.edit { it[Keys.USE_DARK_THEME] = enabled }
    }
}
