package com.example

import com.example.data.local.SchedulerType
import com.example.engine.ClipTokenizer
import com.example.engine.DiffusionScheduler
import com.example.engine.formatByteSize
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ForgeCoreUnitTest {

    @Test
    fun clipTokenizer_producesFixed77TokensWithBosAndEos() {
        val tokenizer = ClipTokenizer.loadFromFiles(null, null)
        val tokens = tokenizer.encode("cyberpunk neon alley rain reflections")
        assertEquals(ClipTokenizer.MAX_LENGTH, tokens.size)
        assertEquals(ClipTokenizer.BOS_TOKEN_ID, tokens[0])
        assertEquals(ClipTokenizer.EOS_TOKEN_ID, tokens.last())
    }

    @Test
    fun clipTokenizer_passesRawTextWithoutFiltering() {
        val vocab = mapOf(
            "raw</w>" to 101,
            "uncensored</w>" to 202,
            "art</w>" to 303
        )
        val tokenizer = ClipTokenizer(vocab, emptyMap())
        val tokens = tokenizer.encode("raw uncensored art")
        assertEquals(ClipTokenizer.BOS_TOKEN_ID, tokens[0])
        assertEquals(101, tokens[1])
        assertEquals(202, tokens[2])
        assertEquals(303, tokens[3])
        assertEquals(ClipTokenizer.EOS_TOKEN_ID, tokens[4])
    }

    @Test
    fun diffusionScheduler_deterministicLatentsAndFiniteSteps() {
        val s1 = DiffusionScheduler(SchedulerType.EULER, numInferenceSteps = 8, seed = 42L)
        val s2 = DiffusionScheduler(SchedulerType.EULER, numInferenceSteps = 8, seed = 42L)
        val l1 = DiffusionScheduler.generateGaussianLatents(42L, 64, s1.initNoiseSigma)
        val l2 = DiffusionScheduler.generateGaussianLatents(42L, 64, s2.initNoiseSigma)
        assertArrayEquals(l1, l2, 1e-6f)

        for (type in SchedulerType.entries) {
            val sched = DiffusionScheduler(type, numInferenceSteps = 6, seed = 99L)
            var latents = DiffusionScheduler.generateGaussianLatents(99L, 32, sched.initNoiseSigma)
            val noisePred = FloatArray(32) { 0.1f }
            for (step in 0 until sched.timesteps.size) {
                latents = sched.step(noisePred, step, latents)
            }
            assertTrue("Expected finite values for $type", latents.all { it.isFinite() })
        }
    }

    @Test
    fun formatByteSize_formatsHumanReadableUnits() {
        assertEquals("0 B", formatByteSize(0))
        assertEquals("512 KB", formatByteSize(512L * 1024L))
        assertEquals("1.50 GB", formatByteSize((1.5 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun modelCatalog_evaluatesDeviceCompatibilityAccurately() {
        val snapdragonFlagship = com.example.engine.HardwareSnapshot(
            availableRamMb = 6200,
            totalRamMb = 12000,
            usedAppHeapMb = 64,
            maxAppHeapMb = 512,
            isLowMemory = false,
            socLabel = "Qualcomm SM8650",
            acceleratorHint = "Snapdragon • NNAPI / QNN NPU",
            cpuCores = 8,
            recommendedMaxResolution = 512,
            isSnapdragon = true,
            isArm64 = true
        )
        val nonSnapdragonBudget = snapdragonFlagship.copy(
            availableRamMb = 1400,
            totalRamMb = 4000,
            socLabel = "MediaTek MT6833",
            isSnapdragon = false
        )

        val qnnModel = com.example.data.local.ImageModelCatalog.entries.first { it.id == "xororz_sd_qnn" }
        val turboOnnx = com.example.data.local.ImageModelCatalog.entries.first { it.id == "sd_turbo_onnx" }
        val sdxlHeavy = com.example.data.local.ImageModelCatalog.entries.first { it.id == "ogam_juggernaut_xl" }

        assertEquals(
            com.example.data.local.CompatibilityTier.RECOMMENDED,
            com.example.data.local.ImageModelCatalog.evaluateCompatibility(qnnModel, snapdragonFlagship).tier
        )
        assertEquals(
            com.example.data.local.CompatibilityTier.LIMITED,
            com.example.data.local.ImageModelCatalog.evaluateCompatibility(qnnModel, nonSnapdragonBudget).tier
        )
        assertEquals(
            com.example.data.local.CompatibilityTier.COMPATIBLE,
            com.example.data.local.ImageModelCatalog.evaluateCompatibility(turboOnnx, nonSnapdragonBudget).tier
        )
        assertEquals(
            com.example.data.local.CompatibilityTier.LIMITED,
            com.example.data.local.ImageModelCatalog.evaluateCompatibility(sdxlHeavy, nonSnapdragonBudget).tier
        )
    }
}
