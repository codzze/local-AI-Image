package com.example.engine

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.graphics.Bitmap
import android.graphics.Color
import com.example.data.local.AppPreferences
import com.example.data.local.LocalModelEntity
import com.example.data.local.SchedulerType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.nio.LongBuffer
import java.nio.ShortBuffer
import kotlin.coroutines.coroutineContext

data class GenerationRequest(
    val prompt: String,
    val negativePrompt: String,
    val width: Int,
    val height: Int,
    val steps: Int,
    val cfgScale: Float,
    val seed: Long,
    val scheduler: SchedulerType
)

data class InferenceProgress(
    val stageName: String,
    val currentStep: Int,
    val totalSteps: Int,
    val detail: String
) {
    val fraction: Float
        get() = if (totalSteps > 0) (currentStep.toFloat() / totalSteps.toFloat()).coerceIn(0f, 1f) else 0f
}

class OnnxDiffusionEngine(
    private val storageManager: ModelFileStorageManager,
    private val memoryMonitor: HardwareMemoryMonitor
) {
    private val ortEnv: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }

    @Volatile
    private var activeSession: OrtSession? = null

    init {
        memoryMonitor.registerMemoryEvictionListener {
            evictActiveSession()
        }
    }

    fun evictActiveSession() {
        val current = activeSession
        activeSession = null
        runCatching { current?.close() }
    }

    suspend fun generate(
        model: LocalModelEntity,
        request: GenerationRequest,
        prefs: AppPreferences,
        onProgress: (InferenceProgress) -> Unit
    ): Bitmap = withContext(Dispatchers.Default) {
        val modelDir = File(model.directoryPath)
        val inspection = storageManager.inspectModelDirectory(modelDir)

        val textEncoderFile = inspection.textEncoderFile
            ?: throw IllegalStateException("Missing text_encoder.onnx in model '${model.displayName}'.")
        val unetFile = inspection.unetFile
            ?: throw IllegalStateException("Missing unet.onnx in model '${model.displayName}'.")
        val vaeFile = inspection.vaeDecoderFile
            ?: throw IllegalStateException("Missing vae_decoder.onnx in model '${model.displayName}'.")

        val latentH = (request.height / 8).coerceAtLeast(16)
        val latentW = (request.width / 8).coerceAtLeast(16)
        val latentSize = 4 * latentH * latentW

        try {
            // Stage 0: Tokenize raw prompt & negative prompt verbatim (zero content filtering)
            onProgress(
                InferenceProgress(
                    stageName = "Tokenizing",
                    currentStep = 0,
                    totalSteps = request.steps,
                    detail = "CLIP BPE encoding raw prompt"
                )
            )
            coroutineContext.ensureActive()
            val tokenizer = ClipTokenizer.loadFromFiles(inspection.vocabFile, inspection.mergesFile)
            val condTokens = tokenizer.encode(request.prompt)
            val uncondTokens = tokenizer.encode(request.negativePrompt)

            // Stage 1: Text Encoder (loaded, executed, and immediately evicted to minimize RAM)
            onProgress(
                InferenceProgress(
                    stageName = "Text Encoder",
                    currentStep = 0,
                    totalSteps = request.steps,
                    detail = "Running CLIP transformer on-device"
                )
            )
            coroutineContext.ensureActive()
            val (condEmbed, uncondEmbed, embedShape) = runTextEncoderStage(
                textEncoderFile = textEncoderFile,
                condTokens = condTokens,
                uncondTokens = uncondTokens,
                prefs = prefs
            )
            if (prefs.aggressiveMemoryUnload) {
                evictActiveSession()
                System.gc()
                memoryMonitor.refresh()
            }

            // Stage 2: UNet Denoising Loop
            val scheduler = DiffusionScheduler(
                type = request.scheduler,
                numInferenceSteps = request.steps,
                seed = request.seed
            )
            var latents = DiffusionScheduler.generateGaussianLatents(
                seed = request.seed,
                size = latentSize,
                initSigma = scheduler.initNoiseSigma
            )

            latents = runUnetStage(
                unetFile = unetFile,
                initialLatents = latents,
                latentH = latentH,
                latentW = latentW,
                condEmbed = condEmbed,
                uncondEmbed = uncondEmbed,
                embedShape = embedShape,
                scheduler = scheduler,
                cfgScale = request.cfgScale,
                prefs = prefs,
                onProgress = onProgress
            )
            if (prefs.aggressiveMemoryUnload) {
                evictActiveSession()
                System.gc()
                memoryMonitor.refresh()
            }

            // Stage 3: VAE Decoder (scales latent by 1/0.18215 and decodes to ARGB Bitmap)
            onProgress(
                InferenceProgress(
                    stageName = "VAE Decode",
                    currentStep = request.steps,
                    totalSteps = request.steps,
                    detail = "Decoding latent tensor to ${request.width}×${request.height} RGB"
                )
            )
            coroutineContext.ensureActive()
            val bitmap = runVaeDecoderStage(
                vaeFile = vaeFile,
                latents = latents,
                latentH = latentH,
                latentW = latentW,
                targetWidth = request.width,
                targetHeight = request.height,
                prefs = prefs
            )
            bitmap
        } finally {
            evictActiveSession()
            if (prefs.aggressiveMemoryUnload) {
                System.gc()
            }
            memoryMonitor.refresh()
        }
    }

    private fun createSession(modelFile: File, prefs: AppPreferences): OrtSession {
        evictActiveSession()
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(prefs.cpuThreadCount)
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            setMemoryPatternOptimization(true)
            setCPUArenaAllocator(!prefs.aggressiveMemoryUnload)
            if (prefs.useNnapiDelegate) {
                runCatching { addNnapi() }
            }
        }
        val session = ortEnv.createSession(modelFile.absolutePath, options)
        activeSession = session
        return session
    }

    private data class TextEmbeddings(
        val cond: FloatArray,
        val uncond: FloatArray,
        val shape: LongArray
    )

    private fun runTextEncoderStage(
        textEncoderFile: File,
        condTokens: IntArray,
        uncondTokens: IntArray,
        prefs: AppPreferences
    ): TextEmbeddings {
        val session = createSession(textEncoderFile, prefs)
        val inputName = session.inputNames.first()
        val inputInfo = session.inputInfo[inputName]?.info as? TensorInfo
        val inputType = inputInfo?.type ?: OnnxJavaType.INT32

        fun encodeSingle(tokens: IntArray): Pair<FloatArray, LongArray> {
            val tensor = createIntTokenTensor(tokens, inputType)
            tensor.use { t ->
                session.run(mapOf(inputName to t)).use { outputs ->
                    val outTensor = outputs[0] as OnnxTensor
                    val shape = outTensor.info.shape
                    val flat = extractFloatArray(outTensor)
                    return flat to shape
                }
            }
        }

        val (cond, shape) = encodeSingle(condTokens)
        val (uncond, _) = encodeSingle(uncondTokens)
        return TextEmbeddings(cond, uncond, shape)
    }

    private suspend fun runUnetStage(
        unetFile: File,
        initialLatents: FloatArray,
        latentH: Int,
        latentW: Int,
        condEmbed: FloatArray,
        uncondEmbed: FloatArray,
        embedShape: LongArray,
        scheduler: DiffusionScheduler,
        cfgScale: Float,
        prefs: AppPreferences,
        onProgress: (InferenceProgress) -> Unit
    ): FloatArray {
        val session = createSession(unetFile, prefs)
        val inputsInfo = session.inputInfo

        val sampleName = inputsInfo.keys.firstOrNull { it.contains("sample", ignoreCase = true) }
            ?: inputsInfo.keys.elementAt(0)
        val timestepName = inputsInfo.keys.firstOrNull { it.contains("time", ignoreCase = true) }
            ?: inputsInfo.keys.elementAt(1)
        val hiddenName = inputsInfo.keys.firstOrNull {
            it.contains("hidden", ignoreCase = true) || it.contains("encoder", ignoreCase = true)
        } ?: inputsInfo.keys.elementAt(2)

        val sampleType = (inputsInfo[sampleName]?.info as? TensorInfo)?.type ?: OnnxJavaType.FLOAT
        val timestepInfo = inputsInfo[timestepName]?.info as? TensorInfo
        val timestepType = timestepInfo?.type ?: OnnxJavaType.FLOAT
        val timestepRank = timestepInfo?.shape?.size ?: 1
        val hiddenType = (inputsInfo[hiddenName]?.info as? TensorInfo)?.type ?: OnnxJavaType.FLOAT

        val sampleShape = longArrayOf(1L, 4L, latentH.toLong(), latentW.toLong())
        val seqLen = if (embedShape.size >= 2) embedShape[1] else 77L
        val hiddenDim = if (embedShape.size >= 3) embedShape[2] else (condEmbed.size / seqLen).coerceAtLeast(1L)
        val hiddenShape = longArrayOf(1L, seqLen, hiddenDim)

        var latents = initialLatents
        val totalSteps = scheduler.timesteps.size

        for (stepIdx in 0 until totalSteps) {
            coroutineContext.ensureActive()
            val t = scheduler.timesteps[stepIdx]
            onProgress(
                InferenceProgress(
                    stageName = "UNet Denoising",
                    currentStep = stepIdx + 1,
                    totalSteps = totalSteps,
                    detail = "Step ${stepIdx + 1}/$totalSteps • t=$t • ${scheduler.type.label}"
                )
            )

            val scaledInput = scheduler.scaleModelInput(latents, stepIdx)

            fun runUnetSingle(embed: FloatArray): FloatArray {
                val sampleTensor = createFloatTensor(scaledInput, sampleShape, sampleType)
                val timeTensor = createTimestepTensor(t, timestepType, timestepRank)
                val embedTensor = createFloatTensor(embed, hiddenShape, hiddenType)
                return sampleTensor.use { s ->
                    timeTensor.use { ts ->
                        embedTensor.use { h ->
                            val feed = mapOf(
                                sampleName to s,
                                timestepName to ts,
                                hiddenName to h
                            )
                            session.run(feed).use { outputs ->
                                extractFloatArray(outputs[0] as OnnxTensor)
                            }
                        }
                    }
                }
            }

            // Execute uncond & cond sequentially (batch=1) to halve peak mobile UNet RAM!
            val noisePred = if (cfgScale > 1.01f) {
                val noiseUncond = runUnetSingle(uncondEmbed)
                coroutineContext.ensureActive()
                val noiseCond = runUnetSingle(condEmbed)
                FloatArray(noiseCond.size) { i ->
                    noiseUncond[i] + cfgScale * (noiseCond[i] - noiseUncond[i])
                }
            } else {
                runUnetSingle(condEmbed)
            }

            latents = scheduler.step(noisePred, stepIdx, latents)
        }
        return latents
    }

    private fun runVaeDecoderStage(
        vaeFile: File,
        latents: FloatArray,
        latentH: Int,
        latentW: Int,
        targetWidth: Int,
        targetHeight: Int,
        prefs: AppPreferences
    ): Bitmap {
        val session = createSession(vaeFile, prefs)
        val inputName = session.inputNames.first()
        val inputType = (session.inputInfo[inputName]?.info as? TensorInfo)?.type ?: OnnxJavaType.FLOAT

        val scaledLatents = FloatArray(latents.size) { i -> latents[i] / 0.18215f }
        val shape = longArrayOf(1L, 4L, latentH.toLong(), latentW.toLong())

        val decoded = createFloatTensor(scaledLatents, shape, inputType).use { tensor ->
            session.run(mapOf(inputName to tensor)).use { outputs ->
                val outTensor = outputs[0] as OnnxTensor
                val outShape = outTensor.info.shape
                val data = extractFloatArray(outTensor)
                val outH = if (outShape.size >= 4) outShape[2].toInt() else targetHeight
                val outW = if (outShape.size >= 4) outShape[3].toInt() else targetWidth
                Triple(data, outW, outH)
            }
        }

        val (rgb, w, h) = decoded
        val pixels = IntArray(w * h)
        val channelStride = w * h
        for (y in 0 until h) {
            for (x in 0 until w) {
                val idx = y * w + x
                val r = (((rgb[idx] / 2f) + 0.5f).coerceIn(0f, 1f) * 255f).toInt()
                val g = (((rgb[channelStride + idx] / 2f) + 0.5f).coerceIn(0f, 1f) * 255f).toInt()
                val b = (((rgb[2 * channelStride + idx] / 2f) + 0.5f).coerceIn(0f, 1f) * 255f).toInt()
                pixels[idx] = Color.rgb(r, g, b)
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun createIntTokenTensor(tokens: IntArray, type: OnnxJavaType): OnnxTensor {
        val shape = longArrayOf(1L, tokens.size.toLong())
        return if (type == OnnxJavaType.INT64) {
            val longs = LongArray(tokens.size) { tokens[it].toLong() }
            OnnxTensor.createTensor(ortEnv, LongBuffer.wrap(longs), shape)
        } else {
            OnnxTensor.createTensor(ortEnv, IntBuffer.wrap(tokens), shape)
        }
    }

    private fun createTimestepTensor(t: Int, type: OnnxJavaType, rank: Int): OnnxTensor {
        val shape = if (rank == 0) longArrayOf() else longArrayOf(1L)
        return when (type) {
            OnnxJavaType.INT64 -> OnnxTensor.createTensor(ortEnv, LongBuffer.wrap(longArrayOf(t.toLong())), shape)
            OnnxJavaType.INT32 -> OnnxTensor.createTensor(ortEnv, IntBuffer.wrap(intArrayOf(t)), shape)
            OnnxJavaType.FLOAT16 -> {
                val shorts = shortArrayOf(floatToHalf(t.toFloat()))
                OnnxTensor.createTensor(ortEnv, ShortBuffer.wrap(shorts), shape, OnnxJavaType.FLOAT16)
            }
            else -> OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(floatArrayOf(t.toFloat())), shape)
        }
    }

    private fun createFloatTensor(data: FloatArray, shape: LongArray, type: OnnxJavaType): OnnxTensor {
        return if (type == OnnxJavaType.FLOAT16) {
            val shorts = ShortArray(data.size) { i -> floatToHalf(data[i]) }
            OnnxTensor.createTensor(ortEnv, ShortBuffer.wrap(shorts), shape, OnnxJavaType.FLOAT16)
        } else {
            OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(data), shape)
        }
    }

    private fun extractFloatArray(tensor: OnnxTensor): FloatArray {
        val info = tensor.info
        val totalElements = info.numElements.toInt()
        return when (info.type) {
            OnnxJavaType.FLOAT16 -> {
                val buf = tensor.byteBuffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                FloatArray(totalElements) { halfToFloat(buf.get()) }
            }
            else -> {
                val fb = tensor.floatBuffer
                FloatArray(totalElements).also { fb.get(it) }
            }
        }
    }

    private fun floatToHalf(value: Float): Short {
        val bits = java.lang.Float.floatToIntBits(value)
        val sign = (bits ushr 16) and 0x8000
        val exp = ((bits ushr 23) and 0xFF) - 127 + 15
        var frac = (bits and 0x007FFFFF) ushr 13
        return when {
            exp <= 0 -> sign.toShort()
            exp >= 31 -> (sign or 0x7C00).toShort()
            else -> (sign or (exp shl 10) or frac).toShort()
        }
    }

    private fun halfToFloat(hbits: Short): Float {
        val h = hbits.toInt() and 0xFFFF
        val sign = (h and 0x8000) shl 16
        val exp = (h ushr 10) and 0x1F
        val mant = h and 0x03FF
        val bits = when (exp) {
            0 -> {
                if (mant == 0) {
                    sign
                } else {
                    var m = mant
                    var e = 127 - 14
                    while ((m and 0x0400) == 0) {
                        m = m shl 1
                        e--
                    }
                    m = m and 0x03FF
                    sign or (e shl 23) or (m shl 13)
                }
            }
            31 -> sign or 0x7F800000 or (mant shl 13)
            else -> sign or ((exp + 127 - 15) shl 23) or (mant shl 13)
        }
        return java.lang.Float.intBitsToFloat(bits)
    }
}
