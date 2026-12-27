package com.ganji.tts

import android.util.Log
import java.util.Locale

object RavyarNativeDsp {
    private val loaded: Boolean = try {
        System.loadLibrary("ravyar_dsp")
        true
    } catch (t: Throwable) {
        Log.w("RavyarDSP", "libravyar_dsp unavailable on this ABI", t)
        false
    }

    fun isLoaded(): Boolean = loaded

    fun profileForSpeaker(speaker: String): Int {
        val s = speaker.trim().lowercase(Locale.ROOT)
        return when {
            s == "parisa" || s.contains("parisa") -> 0 // پریسا خام (Bypass)
            s == "voice2" || s.contains("voice2") -> 2 // صدای ۲ (مرد — نسخه B)
            s == "voice1" || s.contains("voice1") -> 1 // صدای ۱ (زن — نسخه B)
            else -> 0
        }
    }

    @JvmStatic external fun nativeCreate(profile: Int): Long
    @JvmStatic external fun nativeReset(handle: Long, profile: Int)
    @JvmStatic external fun nativeProcess(handle: Long, pcm: FloatArray): FloatArray
    @JvmStatic external fun nativeFlush(handle: Long): FloatArray
    @JvmStatic external fun nativeDestroy(handle: Long)
}
