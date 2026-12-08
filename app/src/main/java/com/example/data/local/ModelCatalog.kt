package com.example.data.local

import com.example.engine.HardwareSnapshot

enum class CatalogDownloadMode {
    /** Multi-file ONNX pipeline repo (text_encoder, unet, vae_decoder, tokenizer; safety_checker skipped) */
    ONNX_PIPELINE_REPO,
    /** Hugging Face repo containing downloadable .zip or .gguf variant files picked dynamically */
    VARIANT_ARCHIVE_REPO
}

enum class CompatibilityTier(val badgeLabel: String) {
    RECOMMENDED("Recommended"),
    COMPATIBLE("Compatible"),
    LIMITED("Heavy / Specific HW")
}

data class CompatibilityAssessment(
    val tier: CompatibilityTier,
    val reason: String
)

data class CatalogModelSpec(
    val id: String,
    val name: String,
    val repoId: String,
    val revision: String = "main",
    val summary: String,
    val engineType: EngineType,
    val quantization: QuantizationType,
    val downloadMode: CatalogDownloadMode,
    val estimatedSizeLabel: String,
    val minRamMb: Int,
    val recommendedRamMb: Int,
    val requiresSnapdragonNpu: Boolean = false,
    val defaultSteps: Int = 12,
    val defaultResolution: Int = 512,
    val tags: List<String> = emptyList()
) {
    val huggingFaceWebUrl: String
        get() = "https://huggingface.co/$repoId"
}

object ImageModelCatalog {
    val entries: List<CatalogModelSpec> = listOf(
        // 1. On-Device Native ONNX Runtime Models (run directly inside APK, zero extra daemon)
        CatalogModelSpec(
            id = "sd_turbo_onnx",
            name = "SD-Turbo ONNX (4-Step Fast)",
            repoId = "tlwu/sd-turbo-onnxruntime",
            summary = "Distilled real-time Stable Diffusion Turbo in FP16 ONNX. Generates crisp 512×512 images in 4–6 steps directly on-device.",
            engineType = EngineType.ONNX_LOCAL,
            quantization = QuantizationType.FP16,
            downloadMode = CatalogDownloadMode.ONNX_PIPELINE_REPO,
            estimatedSizeLabel = "~2.1 GB",
            minRamMb = 3200,
            recommendedRamMb = 5500,
            defaultSteps = 4,
            defaultResolution = 512,
            tags = listOf("On-Device ONNX", "4-Step Fast", "Uncensored")
        ),
        CatalogModelSpec(
            id = "sd15_fp16_onnx",
            name = "Stable Diffusion v1.5 FP16 ONNX",
            repoId = "tlwu/stable-diffusion-v1-5-onnxruntime",
            summary = "Optimized FP16 ONNX conversion of Stable Diffusion 1.5 with stage-by-stage RAM unloading for mobile devices.",
            engineType = EngineType.ONNX_LOCAL,
            quantization = QuantizationType.FP16,
            downloadMode = CatalogDownloadMode.ONNX_PIPELINE_REPO,
            estimatedSizeLabel = "~2.4 GB",
            minRamMb = 3500,
            recommendedRamMb = 6000,
            defaultSteps = 12,
            defaultResolution = 512,
            tags = listOf("On-Device ONNX", "FP16", "Versatile")
        ),
        CatalogModelSpec(
            id = "sd15_community_onnx",
            name = "Stable Diffusion v1.5 Community ONNX",
            repoId = "onnx-community/stable-diffusion-v1-5-ONNX",
            summary = "Standard Optimum ONNX Stable Diffusion 1.5 pipeline (safety checker excluded automatically during download).",
            engineType = EngineType.ONNX_LOCAL,
            quantization = QuantizationType.FP32,
            downloadMode = CatalogDownloadMode.ONNX_PIPELINE_REPO,
            estimatedSizeLabel = "~3.4 GB",
            minRamMb = 4500,
            recommendedRamMb = 7500,
            defaultSteps = 15,
            defaultResolution = 512,
            tags = listOf("On-Device ONNX", "Uncensored")
        ),

        // 2. OGAM / Local Dream Mobile Packs (QNN NPU & MNN CPU/GPU)
        CatalogModelSpec(
            id = "xororz_sd_qnn",
            name = "Local Dream QNN NPU Packs (SD 1.5)",
            repoId = "xororz/sd-qnn",
            summary = "Official OGAM / Local Dream Snapdragon Hexagon NPU packs (AbsoluteReality, Anything, DreamShaper) for 3–6s generation.",
            engineType = EngineType.LOCAL_DREAM_IPC,
            quantization = QuantizationType.QNN,
            downloadMode = CatalogDownloadMode.VARIANT_ARCHIVE_REPO,
            estimatedSizeLabel = "1.2–1.9 GB (.zip)",
            minRamMb = 4000,
            recommendedRamMb = 6000,
            requiresSnapdragonNpu = true,
            defaultSteps = 16,
            defaultResolution = 512,
            tags = listOf("OGAM QNN", "Snapdragon NPU", "Ultra Fast")
        ),
        CatalogModelSpec(
            id = "xororz_sd_mnn",
            name = "Local Dream MNN Packs (Universal CPU/GPU)",
            repoId = "xororz/sd-mnn",
            summary = "Official OGAM / Local Dream MNN quantized checkpoints for non-Snapdragon and budget Android phones.",
            engineType = EngineType.LOCAL_DREAM_IPC,
            quantization = QuantizationType.MNN,
            downloadMode = CatalogDownloadMode.VARIANT_ARCHIVE_REPO,
            estimatedSizeLabel = "1.1–1.8 GB (.zip)",
            minRamMb = 3000,
            recommendedRamMb = 4500,
            defaultSteps = 12,
            defaultResolution = 512,
            tags = listOf("OGAM MNN", "Low-RAM", "Any SoC")
        ),

        // 3. Official Off Grid AI (off-grid-ai) Uncensored SDXL GGUF Checkpoints
        CatalogModelSpec(
            id = "ogam_dreamshaper_xl_turbo",
            name = "DreamShaper XL v2 Turbo (OGAM GGUF)",
            repoId = "off-grid-ai/dreamshaper-xl-v2-turbo-GGUF",
            summary = "Official off-grid-ai quantized SDXL Turbo checkpoint (Q4_K / Q8_0) for fast 4–6 step local SDXL rendering.",
            engineType = EngineType.LOCAL_DREAM_IPC,
            quantization = QuantizationType.INT8,
            downloadMode = CatalogDownloadMode.VARIANT_ARCHIVE_REPO,
            estimatedSizeLabel = "2.2–4.0 GB (.gguf)",
            minRamMb = 5500,
            recommendedRamMb = 8000,
            defaultSteps = 6,
            defaultResolution = 768,
            tags = listOf("OGAM GGUF", "SDXL Turbo", "Uncensored")
        ),
        CatalogModelSpec(
            id = "ogam_realvisxl_lightning",
            name = "RealVisXL v5.0 Lightning (OGAM GGUF)",
            repoId = "off-grid-ai/realvisxl-v5.0-lightning-GGUF",
            summary = "Photorealistic uncensored SDXL Lightning converted by off-grid-ai for local sd.cpp / OGAM servers.",
            engineType = EngineType.LOCAL_DREAM_IPC,
            quantization = QuantizationType.INT8,
            downloadMode = CatalogDownloadMode.VARIANT_ARCHIVE_REPO,
            estimatedSizeLabel = "2.2–4.2 GB (.gguf)",
            minRamMb = 5500,
            recommendedRamMb = 8000,
            defaultSteps = 6,
            defaultResolution = 768,
            tags = listOf("OGAM GGUF", "Photoreal", "Lightning")
        ),
        CatalogModelSpec(
            id = "ogam_juggernaut_xl",
            name = "Juggernaut XL v9 (OGAM GGUF)",
            repoId = "off-grid-ai/juggernaut-xl-v9-GGUF",
            summary = "High-detail cinematic photorealism SDXL weights quantized by off-grid-ai for private local generation.",
            engineType = EngineType.LOCAL_DREAM_IPC,
            quantization = QuantizationType.INT8,
            downloadMode = CatalogDownloadMode.VARIANT_ARCHIVE_REPO,
            estimatedSizeLabel = "2.4–4.4 GB (.gguf)",
            minRamMb = 6000,
            recommendedRamMb = 9000,
            defaultSteps = 16,
            defaultResolution = 768,
            tags = listOf("OGAM GGUF", "Photoreal", "Uncensored")
        ),
        CatalogModelSpec(
            id = "ogam_animagine_xl",
            name = "Animagine XL 4.0 (OGAM GGUF)",
            repoId = "off-grid-ai/animagine-xl-4.0-GGUF",
            summary = "High-resolution anime & illustration SDXL checkpoint quantized by off-grid-ai (Q4_K_S & Q8_0).",
            engineType = EngineType.LOCAL_DREAM_IPC,
            quantization = QuantizationType.INT8,
            downloadMode = CatalogDownloadMode.VARIANT_ARCHIVE_REPO,
            estimatedSizeLabel = "2.3–4.2 GB (.gguf)",
            minRamMb = 6000,
            recommendedRamMb = 9000,
            defaultSteps = 16,
            defaultResolution = 768,
            tags = listOf("OGAM GGUF", "Anime", "Uncensored")
        ),
        CatalogModelSpec(
            id = "ogam_pony_v6_xl",
            name = "Pony Diffusion v6 XL (OGAM GGUF)",
            repoId = "off-grid-ai/pony-diffusion-v6-xl-GGUF",
            summary = "Unrestricted stylized artwork SDXL model converted by off-grid-ai for zero-censorship local creation.",
            engineType = EngineType.LOCAL_DREAM_IPC,
            quantization = QuantizationType.INT8,
            downloadMode = CatalogDownloadMode.VARIANT_ARCHIVE_REPO,
            estimatedSizeLabel = "2.3–4.2 GB (.gguf)",
            minRamMb = 6000,
            recommendedRamMb = 9000,
            defaultSteps = 16,
            defaultResolution = 768,
            tags = listOf("OGAM GGUF", "Stylized", "Uncensored")
        )
    )

    fun evaluateCompatibility(
        spec: CatalogModelSpec,
        hardware: HardwareSnapshot
    ): CompatibilityAssessment {
        val totalRam = hardware.totalRamMb

        if (spec.requiresSnapdragonNpu && !hardware.isSnapdragon) {
            return CompatibilityAssessment(
                tier = CompatibilityTier.LIMITED,
                reason = "Requires Qualcomm Snapdragon NPU (detected: ${hardware.socLabel})"
            )
        }

        if (totalRam < spec.minRamMb) {
            val needGb = String.format(java.util.Locale.US, "%.1f GB", spec.minRamMb / 1024f)
            val haveGb = String.format(java.util.Locale.US, "%.1f GB", totalRam / 1024f)
            return CompatibilityAssessment(
                tier = CompatibilityTier.LIMITED,
                reason = "Needs ~$needGb RAM (this device has $haveGb)"
            )
        }

        if (spec.requiresSnapdragonNpu && hardware.isSnapdragon && totalRam >= spec.recommendedRamMb) {
            return CompatibilityAssessment(
                tier = CompatibilityTier.RECOMMENDED,
                reason = "Matches Snapdragon NPU + ${totalRam / 1024} GB RAM"
            )
        }

        if (spec.engineType == EngineType.ONNX_LOCAL && totalRam >= spec.recommendedRamMb) {
            return CompatibilityAssessment(
                tier = CompatibilityTier.RECOMMENDED,
                reason = "Runs natively on-device • ${hardware.cpuCores} cores + stage RAM eviction"
            )
        }

        if (totalRam >= spec.recommendedRamMb) {
            return CompatibilityAssessment(
                tier = CompatibilityTier.RECOMMENDED,
                reason = "Great fit for your ${totalRam / 1024} GB RAM device"
            )
        }

        return CompatibilityAssessment(
            tier = CompatibilityTier.COMPATIBLE,
            reason = if (spec.engineType == EngineType.ONNX_LOCAL) {
                "Runs on-device with Aggressive Stage RAM Eviction enabled"
            } else {
                "Compatible via local OGAM/sd.cpp daemon (pick Q4_K / 256–384px)"
            }
        )
    }
}
