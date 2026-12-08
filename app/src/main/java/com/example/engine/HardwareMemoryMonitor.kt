package com.example.engine

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

data class HardwareSnapshot(
    val availableRamMb: Int,
    val totalRamMb: Int,
    val usedAppHeapMb: Int,
    val maxAppHeapMb: Int,
    val isLowMemory: Boolean,
    val socLabel: String,
    val acceleratorHint: String,
    val cpuCores: Int,
    val recommendedMaxResolution: Int,
    val isSnapdragon: Boolean = false,
    val isArm64: Boolean = true,
    val lastTrimLevel: Int? = null
) {
    val freeRamRatio: Float
        get() = if (totalRamMb > 0) (availableRamMb.toFloat() / totalRamMb.toFloat()).coerceIn(0f, 1f) else 0f

    val usedRamMb: Int
        get() = (totalRamMb - availableRamMb).coerceAtLeast(0)
}

class HardwareMemoryMonitor(private val context: Context) {
    private val activityManager =
        context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

    private val _snapshot = MutableStateFlow(readSnapshot())
    val snapshot: StateFlow<HardwareSnapshot> = _snapshot.asStateFlow()

    private val trimListeners = mutableListOf<() -> Unit>()

    fun registerMemoryEvictionListener(listener: () -> Unit) {
        synchronized(trimListeners) {
            trimListeners.add(listener)
        }
    }

    fun refresh(): HardwareSnapshot {
        val fresh = readSnapshot(_snapshot.value.lastTrimLevel)
        _snapshot.value = fresh
        return fresh
    }

    fun onTrimMemory(level: Int) {
        synchronized(trimListeners) {
            trimListeners.forEach { runCatching { it() } }
        }
        _snapshot.value = readSnapshot(level)
    }

    fun forceReleaseHeapHint() {
        synchronized(trimListeners) {
            trimListeners.forEach { runCatching { it() } }
        }
        System.gc()
        refresh()
    }

    private fun readSnapshot(lastTrimLevel: Int? = null): HardwareSnapshot {
        val memInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memInfo)

        val totalMb = (memInfo.totalMem / (1024L * 1024L)).toInt().coerceAtLeast(1)
        val availMb = (memInfo.availMem / (1024L * 1024L)).toInt().coerceAtLeast(0)

        val runtime = Runtime.getRuntime()
        val usedHeapMb = ((runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L)).toInt()
        val maxHeapMb = (runtime.maxMemory() / (1024L * 1024L)).toInt().coerceAtLeast(1)
        val cores = runtime.availableProcessors().coerceAtLeast(1)

        val (socLabel, acceleratorHint, isSnapdragon) = detectSocProfile()
        val isArm64 = Build.SUPPORTED_ABIS.any { it.contains("arm64", ignoreCase = true) }
        val recommendedRes = when {
            totalMb <= 3500 || availMb < 1100 -> 256
            totalMb <= 5800 || availMb < 2000 -> 384
            else -> 512
        }

        return HardwareSnapshot(
            availableRamMb = availMb,
            totalRamMb = totalMb,
            usedAppHeapMb = usedHeapMb,
            maxAppHeapMb = maxHeapMb,
            isLowMemory = memInfo.lowMemory || availMb < 900,
            socLabel = socLabel,
            acceleratorHint = acceleratorHint,
            cpuCores = cores,
            recommendedMaxResolution = recommendedRes,
            isSnapdragon = isSnapdragon,
            isArm64 = isArm64,
            lastTrimLevel = lastTrimLevel
        )
    }

    private fun detectSocProfile(): Triple<String, String, Boolean> {
        val rawSoc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Build.SOC_MANUFACTURER, Build.SOC_MODEL)
                .filter { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
                .joinToString(" ")
        } else {
            ""
        }
        val fallback = listOf(Build.HARDWARE, Build.BOARD)
            .firstOrNull { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
            ?: "ARM64 Device"

        val label = rawSoc.ifBlank { fallback }
        val lower = label.lowercase(Locale.US)
        val isSnapdragon = lower.contains("qualcomm") || lower.contains("qcom") ||
            lower.contains("sm8") || lower.contains("sm7") || lower.contains("sm6") ||
            lower.contains("snapdragon")

        val hint = when {
            isSnapdragon -> "Snapdragon • NNAPI / QNN NPU"
            lower.contains("tensor") || lower.contains("gs1") || lower.contains("gs2") ->
                "Google Tensor • NNAPI TPU"
            lower.contains("exynos") || lower.contains("s5e") ->
                "Exynos • NNAPI / XNNPACK"
            lower.contains("mediatek") || lower.contains("mt6") || lower.contains("dimensity") ->
                "MediaTek • NNAPI APU"
            else -> "CPU XNNPACK + NNAPI"
        }
        return Triple(label, hint, isSnapdragon)
    }
}
