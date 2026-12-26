package com.example.asr

import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

class HardwareAudioEffects(
    private val noiseSuppressor: NoiseSuppressor?,
    private val agc: AutomaticGainControl?
) {
    fun release() {
        runCatching { noiseSuppressor?.release() }
        runCatching { agc?.release() }
    }
}

/**
 * Lightweight, zero-allocation speech preprocessor for 16 kHz mono PCM16 frames:
 *  1. 85 Hz 1-pole high-pass filter (removes DC offset, AC hum, wind & table rumble)
 *  2. Soft noise-floor attenuator (gently lowers steady hiss between words)
 *  3. Smooth RMS Automatic Gain Control + soft peak limiter (normalizes quiet speakers)
 */
class AudioPreprocessor(
    private val sampleRate: Int = 16_000,
    private val targetRms: Float = 0.12f,
    private val maxGain: Float = 5.5f,
    private val noiseFloorRms: Float = 0.008f
) {
    // High-pass filter state (~85 Hz cutoff @ 16 kHz -> alpha ~0.967)
    private val hpAlpha = (1.0f / (1.0f + (2.0f * Math.PI.toFloat() * 85f / sampleRate)))
    private var prevIn = 0f
    private var prevOut = 0f

    // AGC smoothed gain state
    private var currentGain = 1.0f

    fun reset() {
        prevIn = 0f
        prevOut = 0f
        currentGain = 1.0f
    }

    /**
     * Processes PCM16 samples in place and returns the post-filter RMS (0..1).
     */
    fun processInPlace(samples: ShortArray, count: Int, enabled: Boolean): Float {
        if (count <= 0) return 0f
        if (!enabled) {
            return computeRms(samples, count)
        }

        // Step 1: High-pass filter to remove DC offset & low rumble while measuring energy
        var sumSq = 0.0
        for (i in 0 until count) {
            val x = samples[i] / 32768f
            val y = hpAlpha * (prevOut + x - prevIn)
            prevIn = x
            prevOut = y
            sumSq += (y * y).toDouble()
            samples[i] = clampToShort(y * 32768f)
        }
        val rms = sqrt(sumSq / count).toFloat()

        // Step 2: Compute smooth gain (soft expander below noise floor, AGC above)
        val desiredGain = when {
            rms < 0.0002f -> 1.0f
            rms < noiseFloorRms -> {
                val ratio = (rms / noiseFloorRms).coerceIn(0.2f, 1.0f)
                ratio * ratio // gentle downward expansion lowers hiss without hard muting
            }
            else -> (targetRms / rms).coerceIn(0.6f, maxGain)
        }

        val smoothing = if (desiredGain < currentGain) 0.35f else 0.12f
        currentGain = currentGain + (desiredGain - currentGain) * smoothing

        // Step 3: Apply gain with soft saturation limiter to avoid digital clipping
        var outSumSq = 0.0
        for (i in 0 until count) {
            val scaled = (samples[i] / 32768f) * currentGain
            val limited = softLimit(scaled)
            outSumSq += (limited * limited).toDouble()
            samples[i] = clampToShort(limited * 32768f)
        }
        return sqrt(outSumSq / count).toFloat()
    }

    private fun softLimit(x: Float): Float {
        val ax = abs(x)
        if (ax <= 0.85f) return x
        val sign = if (x >= 0f) 1f else -1f
        val excess = ax - 0.85f
        val compressed = 0.85f + 0.145f * (excess / (excess + 0.25f))
        return sign * compressed.coerceAtMost(0.995f)
    }

    private fun clampToShort(v: Float): Short {
        return v.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
    }

    companion object {
        fun computeRms(samples: ShortArray, count: Int): Float {
            if (count <= 0) return 0f
            var sumSq = 0.0
            for (i in 0 until count) {
                val norm = samples[i] / 32768.0
                sumSq += norm * norm
            }
            return sqrt(sumSq / count).toFloat()
        }

        /**
         * Safely attaches Android hardware NoiseSuppressor & AGC when supported by the device.
         */
        fun attachHardwareEffects(audioSessionId: Int, enabled: Boolean): HardwareAudioEffects? {
            if (!enabled || audioSessionId <= 0) return null
            val ns = runCatching {
                if (NoiseSuppressor.isAvailable()) {
                    NoiseSuppressor.create(audioSessionId)?.apply { this.enabled = true }
                } else null
            }.getOrNull()
            val agc = runCatching {
                if (AutomaticGainControl.isAvailable()) {
                    AutomaticGainControl.create(audioSessionId)?.apply { this.enabled = true }
                } else null
            }.getOrNull()
            return if (ns != null || agc != null) HardwareAudioEffects(ns, agc) else null
        }

        /**
         * Simple zero-phase-friendly anti-aliasing boxcar low-pass filter before downsampling.
         */
        fun applyAntiAliasLowPass(mono: FloatArray, sourceRate: Int, targetRate: Int = 16_000): FloatArray {
            if (mono.size < 4 || sourceRate <= targetRate + 4_000) return mono
            val ratio = (sourceRate.toFloat() / targetRate.toFloat()).roundToInt().coerceIn(2, 6)
            val half = ratio / 2
            val out = FloatArray(mono.size)
            for (i in mono.indices) {
                var sum = 0f
                var cnt = 0
                val start = (i - half).coerceAtLeast(0)
                val end = (i + half).coerceAtMost(mono.lastIndex)
                for (j in start..end) {
                    sum += mono[j]
                    cnt++
                }
                out[i] = sum / cnt
            }
            return out
        }
    }
}
