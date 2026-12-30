package com.ganji.tts

import android.media.AudioFormat
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.util.Log
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

class GanjiTtsService : TextToSpeechService() {
    @Volatile private var activeCancel: AtomicBoolean? = null
    @Volatile private var currentLang: String = "fa"

    private fun normalizeLang(lang: String?): String? {
        val l = lang?.trim()?.lowercase(Locale.ROOT) ?: ""
        return when {
            l.isEmpty() || l == "fa" || l == "fas" || l == "per" || l.startsWith("fa-") || l.startsWith("fa_") -> "fa"
            l == "en" || l == "eng" || l.startsWith("en-") || l.startsWith("en_") -> "en"
            else -> null
        }
    }

    override fun onCreate() {
        super.onCreate()
        Thread { try { TtsEngine.ensureInitialized(applicationContext) } catch (_: Exception) {} }.start()
        EnglishEngine.preloadAsync(applicationContext)
        if (RavyarPrefs.getActiveFaEngine(applicationContext) == "cilla") {
            CillaStore.preloadAsync(applicationContext)
        }
    }

    override fun onGetLanguage(): Array<String> =
        if (currentLang == "en") arrayOf("eng", "USA", "") else arrayOf("fas", "IRN", "")

    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?): Int =
        if (normalizeLang(lang) != null) TextToSpeech.LANG_COUNTRY_AVAILABLE else TextToSpeech.LANG_NOT_SUPPORTED

    override fun onLoadLanguage(lang: String?, country: String?, variant: String?): Int {
        val avail = onIsLanguageAvailable(lang, country, variant)
        if (avail >= 0) normalizeLang(lang)?.let { currentLang = it }
        return avail
    }

    override fun onStop() { activeCancel?.set(true) }

    override fun onSynthesizeText(request: SynthesisRequest?, callback: SynthesisCallback?) {
        if (request == null || callback == null) return
        val cancelled = AtomicBoolean(false)
        activeCancel = cancelled
        try {
            val text = request.charSequenceText?.toString().orEmpty()
            val lang = normalizeLang(request.language) ?: currentLang
            val rate = (request.speechRate / 100f).coerceIn(0.4f, 4.0f)
            val pitch = (request.pitch / 100f).coerceIn(0.5f, 2.0f)
            var started = false
            RavyarSynthesizer.synthesize(
                context = applicationContext,
                rawText = text,
                defaultLang = lang,
                baseRate = rate,
                basePitch = pitch,
                isStopped = { cancelled.get() },
                onStart = { sr ->
                    val ok = callback.start(sr, AudioFormat.ENCODING_PCM_16BIT, 1) == TextToSpeech.SUCCESS
                    if (ok) started = true
                    ok
                },
                onAudioBytes = { bytes, length ->
                    if (cancelled.get()) return@synthesize false
                    val maxBuf = (callback.maxBufferSize.coerceIn(512, 4096)) and 1.inv()
                    var off = 0
                    while (off < length && !cancelled.get()) {
                        val cnt = minOf(maxBuf, length - off)
                        if (callback.audioAvailable(bytes, off, cnt) != TextToSpeech.SUCCESS) return@synthesize false
                        off += cnt
                    }
                    !cancelled.get()
                },
            )
            if (started) callback.done()
        } catch (e: Exception) {
            Log.e("RavyarTTS", "Synthesis failed", e)
            cancelled.set(true)
            callback.error()
        } finally {
            if (activeCancel === cancelled) activeCancel = null
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if ((level in TRIM_MEMORY_RUNNING_LOW..TRIM_MEMORY_RUNNING_CRITICAL) || level >= TRIM_MEMORY_BACKGROUND) {
            TtsEngine.trimMemory()
        }
    }
}
