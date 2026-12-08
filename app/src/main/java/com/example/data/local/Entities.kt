package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class EngineType(val label: String) {
    ONNX_LOCAL("ONNX Mobile"),
    LOCAL_DREAM_IPC("OGAM Loopback")
}

enum class QuantizationType(val label: String) {
    INT8("INT8"),
    FP16("FP16"),
    QNN("QNN NPU"),
    MNN("MNN"),
    FP32("FP32"),
    CUSTOM("LOCAL")
}

enum class SchedulerType(val id: String, val label: String) {
    EULER("euler", "Euler"),
    EULER_A("euler_a", "Euler a"),
    DDIM("ddim", "DDIM"),
    DPM_2M("dpm_2m", "DPM++ 2M");

    companion object {
        fun fromId(id: String): SchedulerType = entries.firstOrNull { it.id == id } ?: EULER
    }
}

@Entity(tableName = "local_models")
data class LocalModelEntity(
    @PrimaryKey val id: String,
    val displayName: String,
    val engineType: String,
    val quantization: String,
    val directoryPath: String,
    val sizeBytes: Long,
    val sha256: String,
    val hasTextEncoder: Boolean,
    val hasUnet: Boolean,
    val hasVae: Boolean,
    val hasTokenizer: Boolean,
    val defaultWidth: Int = 512,
    val defaultHeight: Int = 512,
    val isActive: Boolean = false,
    val addedAtEpochMs: Long = System.currentTimeMillis()
) {
    val isOnnxReady: Boolean
        get() = hasTextEncoder && hasUnet && hasVae

    val parsedEngine: EngineType
        get() = runCatching { EngineType.valueOf(engineType) }.getOrDefault(EngineType.ONNX_LOCAL)

    val parsedQuantization: QuantizationType
        get() = runCatching { QuantizationType.valueOf(quantization) }.getOrDefault(QuantizationType.CUSTOM)
}

@Entity(tableName = "generated_images")
data class GeneratedImageEntity(
    @PrimaryKey val id: String,
    val filePath: String,
    val prompt: String,
    val negativePrompt: String,
    val modelName: String,
    val engineType: String,
    val seed: Long,
    val steps: Int,
    val cfgScale: Float,
    val scheduler: String,
    val width: Int,
    val height: Int,
    val inferenceTimeMs: Long,
    val peakRamMb: Int,
    val createdAtEpochMs: Long = System.currentTimeMillis()
)
