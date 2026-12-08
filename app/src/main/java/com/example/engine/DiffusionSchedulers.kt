package com.example.engine

import com.example.data.local.SchedulerType
import java.util.Random
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sqrt

class DiffusionScheduler(
    val type: SchedulerType,
    val numInferenceSteps: Int,
    seed: Long
) {
    private val numTrainTimesteps = 1000
    private val betaStart = 0.00085f
    private val betaEnd = 0.012f
    private val alphasCumprod: FloatArray
    val timesteps: IntArray
    private val sigmas: FloatArray
    private val rng = Random(seed)
    private var prevModelOutput: FloatArray? = null

    init {
        val steps = numInferenceSteps.coerceIn(1, 100)
        alphasCumprod = FloatArray(numTrainTimesteps)
        val sqrtStart = sqrt(betaStart)
        val sqrtEnd = sqrt(betaEnd)
        var prod = 1.0
        for (i in 0 until numTrainTimesteps) {
            val frac = i.toFloat() / (numTrainTimesteps - 1).toFloat()
            val betaSqrt = sqrtStart + frac * (sqrtEnd - sqrtStart)
            val beta = (betaSqrt * betaSqrt).toDouble()
            prod *= (1.0 - beta)
            alphasCumprod[i] = prod.toFloat()
        }

        timesteps = IntArray(steps) { idx ->
            val ratio = if (steps == 1) 0f else idx.toFloat() / (steps - 1).toFloat()
            ((numTrainTimesteps - 1) * (1f - ratio)).toInt().coerceIn(0, numTrainTimesteps - 1)
        }

        sigmas = FloatArray(steps + 1) { idx ->
            if (idx == steps) {
                0f
            } else {
                val alpha = alphasCumprod[timesteps[idx]].coerceIn(1e-6f, 1f)
                sqrt((1f - alpha) / alpha)
            }
        }
    }

    val initNoiseSigma: Float
        get() = when (type) {
            SchedulerType.DDIM -> 1f
            SchedulerType.EULER, SchedulerType.EULER_A, SchedulerType.DPM_2M -> {
                val maxSigma = sigmas.firstOrNull() ?: 1f
                sqrt(maxSigma * maxSigma + 1f)
            }
        }

    fun scaleModelInput(sample: FloatArray, stepIndex: Int): FloatArray {
        if (type == SchedulerType.DDIM) return sample
        val sigma = sigmas[stepIndex]
        val scale = 1f / sqrt(sigma * sigma + 1f)
        return FloatArray(sample.size) { i -> sample[i] * scale }
    }

    fun step(
        modelOutput: FloatArray,
        stepIndex: Int,
        sample: FloatArray
    ): FloatArray {
        return when (type) {
            SchedulerType.EULER -> stepEuler(modelOutput, stepIndex, sample, ancestral = false)
            SchedulerType.EULER_A -> stepEuler(modelOutput, stepIndex, sample, ancestral = true)
            SchedulerType.DDIM -> stepDdim(modelOutput, stepIndex, sample)
            SchedulerType.DPM_2M -> stepDpm2m(modelOutput, stepIndex, sample)
        }
    }

    private fun stepEuler(
        noisePred: FloatArray,
        stepIndex: Int,
        sample: FloatArray,
        ancestral: Boolean
    ): FloatArray {
        val sigma = sigmas[stepIndex]
        val sigmaNext = sigmas[stepIndex + 1]
        val out = FloatArray(sample.size)

        if (!ancestral || sigmaNext <= 0f) {
            val dt = sigmaNext - sigma
            for (i in sample.indices) {
                val predOriginal = sample[i] - sigma * noisePred[i]
                val derivative = (sample[i] - predOriginal) / sigma.coerceAtLeast(1e-6f)
                out[i] = sample[i] + derivative * dt
            }
        } else {
            val sigmaUp = sqrt(
                (sigmaNext * sigmaNext * (sigma * sigma - sigmaNext * sigmaNext)) /
                    (sigma * sigma).coerceAtLeast(1e-6f)
            )
            val sigmaDown = sqrt((sigmaNext * sigmaNext - sigmaUp * sigmaUp).coerceAtLeast(0f))
            val dt = sigmaDown - sigma
            for (i in sample.indices) {
                val predOriginal = sample[i] - sigma * noisePred[i]
                val derivative = (sample[i] - predOriginal) / sigma.coerceAtLeast(1e-6f)
                out[i] = sample[i] + derivative * dt + nextGaussian(rng) * sigmaUp
            }
        }
        return out
    }

    private fun stepDdim(
        noisePred: FloatArray,
        stepIndex: Int,
        sample: FloatArray
    ): FloatArray {
        val t = timesteps[stepIndex]
        val alphaT = alphasCumprod[t]
        val alphaPrev = if (stepIndex + 1 < timesteps.size) alphasCumprod[timesteps[stepIndex + 1]] else 1f
        val sqrtAlphaT = sqrt(alphaT)
        val sqrtOneMinusAlphaT = sqrt((1f - alphaT).coerceAtLeast(0f))
        val sqrtAlphaPrev = sqrt(alphaPrev)
        val sqrtOneMinusAlphaPrev = sqrt((1f - alphaPrev).coerceAtLeast(0f))

        return FloatArray(sample.size) { i ->
            val predX0 = (sample[i] - sqrtOneMinusAlphaT * noisePred[i]) / sqrtAlphaT.coerceAtLeast(1e-6f)
            sqrtAlphaPrev * predX0 + sqrtOneMinusAlphaPrev * noisePred[i]
        }
    }

    private fun stepDpm2m(
        noisePred: FloatArray,
        stepIndex: Int,
        sample: FloatArray
    ): FloatArray {
        val sigma = sigmas[stepIndex].coerceAtLeast(1e-6f)
        val sigmaNext = sigmas[stepIndex + 1]
        val currentX0 = FloatArray(sample.size) { i -> sample[i] - sigma * noisePred[i] }

        if (sigmaNext <= 0f) {
            prevModelOutput = currentX0
            return currentX0
        }

        val prev = prevModelOutput
        val out = FloatArray(sample.size)
        val ratio = sigmaNext / sigma
        if (prev == null || stepIndex == 0) {
            for (i in sample.indices) {
                out[i] = ratio * sample[i] + (1f - ratio) * currentX0[i]
            }
        } else {
            val sigmaPrev = sigmas[stepIndex - 1].coerceAtLeast(1e-6f)
            val h = ln(sigma / sigmaNext)
            val hPrev = ln(sigmaPrev / sigma).coerceAtLeast(1e-6f)
            val r = hPrev / h.coerceAtLeast(1e-6f)
            val coeff = 1f / (2f * r)
            for (i in sample.indices) {
                val d = (1f + coeff) * currentX0[i] - coeff * prev[i]
                out[i] = ratio * sample[i] + (1f - ratio) * d
            }
        }
        prevModelOutput = currentX0
        return out
    }

    companion object {
        fun generateGaussianLatents(seed: Long, size: Int, initSigma: Float): FloatArray {
            val rng = Random(seed)
            return FloatArray(size) { nextGaussian(rng) * initSigma }
        }

        private fun nextGaussian(rng: Random): Float {
            val u1 = rng.nextDouble().coerceAtLeast(1e-12)
            val u2 = rng.nextDouble()
            return (sqrt(-2.0 * ln(u1)) * cos(2.0 * Math.PI * u2)).toFloat()
        }
    }
}
