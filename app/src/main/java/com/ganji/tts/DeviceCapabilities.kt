package com.ganji.tts

import android.os.Build
import android.os.Process
import java.io.File

object DeviceCapabilities {
    private val cachedCillaSupport: Boolean by lazy { detectCillaSupport() }
    fun supportsCilla(): Boolean = cachedCillaSupport
    fun hardwareSummaryFa(): String {
        val arch = if (Process.is64Bit()) "۶۴ بیتی" else "۳۲ بیتی"
        return if (supportsCilla()) {
            "گوشی شما ($arch) از بسته صدای پیشرفته Cilla-Mini پشتیبانی می‌کند."
        } else {
            "گوشی شما ($arch) از Cilla-Mini پشتیبانی نمی‌کند؛ صداهای سبک مانا، پایپر و انگلیسی کاملاً فعال‌اند."
        }
    }
    private fun detectCillaSupport(): Boolean {
        if (!Process.is64Bit()) return false
        if (!Build.SUPPORTED_ABIS.any { it == "arm64-v8a" }) return false
        return try {
            val featureLines = File("/proc/cpuinfo").readLines().filter { it.startsWith("Features", ignoreCase = true) }
            if (featureLines.isEmpty()) return false
            val tokens = featureLines
                .flatMap { it.substringAfter(':', "").trim().split(Regex("\\s+")) }
                .map { it.lowercase() }.toSet()
            tokens.contains("asimddp") && tokens.contains("fphp")
        } catch (_: Exception) { false }
    }
}
