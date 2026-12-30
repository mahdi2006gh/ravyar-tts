package com.ganji.tts

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

object AudioUtils {
    private inline fun safeSample(v: Float): Float = if (v.isFinite()) v else 0f

    fun trimGentle(wav: FloatArray, sr: Int, thr: Float = 0.004f): FloatArray {
        if (wav.size < sr / 20) return wav
        var first = -1; var last = -1
        for (i in wav.indices) {
            val v = safeSample(wav[i])
            if (v != wav[i]) wav[i] = 0f
            if (abs(v) >= thr) { if (first < 0) first = i; last = i }
        }
        if (first < 0 || last <= first) return wav
        val out = wav.copyOfRange(max(0, first - sr * 25 / 1000), min(wav.size, last + sr * 45 / 1000))
        val fade = min(sr * 4 / 1000, out.size / 4)
        if (fade > 1) {
            for (i in 0 until fade) {
                val g = i.toFloat() / fade.toFloat()
                out[i] *= g
                out[out.size - 1 - i] *= g
            }
        }
        return out
    }

    fun normalizePeak(wav: FloatArray, ceiling: Float = 0.92f) {
        var pk = 0f
        for (i in wav.indices) {
            val v = safeSample(wav[i])
            if (v != wav[i]) wav[i] = 0f
            val a = abs(v)
            if (a > pk) pk = a
        }
        if (pk > ceiling && pk > 1e-6f) {
            val g = ceiling / pk
            for (i in wav.indices) wav[i] *= g
        }
    }

    fun matchActiveRms(wav: FloatArray, sr: Int, targetRms: Float = 0.16f, maxPeak: Float = 0.94f): FloatArray {
        if (wav.isEmpty()) return wav
        val hop = max(1, (sr * 0.010f).toInt())
        val win = max(1, (sr * 0.020f).toInt())
        var activeSqSum = 0.0
        var activeCount = 0
        var pk = 0f
        for (i in wav.indices) {
            val v = safeSample(wav[i])
            if (v != wav[i]) wav[i] = 0f
            val a = abs(v)
            if (a > pk) pk = a
        }
        if (pk < 1e-4f) return wav

        if (wav.size >= win) {
            var pos = 0
            while (pos + win <= wav.size) {
                var sum = 0.0
                for (j in 0 until win) {
                    val s = wav[pos + j].toDouble()
                    sum += s * s
                }
                val fRms = sqrt(sum / win)
                if (fRms > 0.015) {
                    activeSqSum += fRms * fRms
                    activeCount++
                }
                pos += hop
            }
        }
        val curRms = if (activeCount > 0) {
            sqrt(activeSqSum / activeCount).toFloat()
        } else {
            var sum = 0.0
            for (v in wav) { val d = v.toDouble(); sum += d * d }
            sqrt(sum / wav.size).toFloat()
        }
        if (!curRms.isFinite() || curRms < 1e-4f) return wav
        var gain = (targetRms / curRms).coerceIn(0.42f, 2.5f)
        if (pk * gain > maxPeak) gain = maxPeak / pk
        if (abs(gain - 1.0f) < 0.02f) return wav
        return FloatArray(wav.size) { i -> (safeSample(wav[i]) * gain).coerceIn(-maxPeak, maxPeak) }
    }

    fun resampleLinear(input: FloatArray, fromSr: Int, toSr: Int): FloatArray {
        if (fromSr == toSr || input.isEmpty()) return input
        val ratio = fromSr.toDouble() / toSr.toDouble()
        val outLen = max(1, (input.size / ratio).roundToInt())
        val out = FloatArray(outLen)
        val lastIdx = input.size - 1
        for (i in 0 until outLen) {
            val srcPos = i * ratio; val idx = srcPos.toInt()
            out[i] = if (idx >= lastIdx) safeSample(input[lastIdx]) else {
                val frac = (srcPos - idx).toFloat()
                safeSample(input[idx]) * (1f - frac) + safeSample(input[idx + 1]) * frac
            }
        }
        return out
    }

    fun floatToShorts(pcm: FloatArray): ShortArray =
        ShortArray(pcm.size) { i ->
            (safeSample(pcm[i]).coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
        }

    fun pcm16(pcm: FloatArray): ByteArray {
        val out = ByteArray(pcm.size * 2)
        for (i in pcm.indices) {
            val s = (safeSample(pcm[i]).coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32768, 32767)
            out[i * 2] = (s and 0xFF).toByte()
            out[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
        }
        return out
    }
}
