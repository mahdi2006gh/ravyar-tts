package com.ganji.tts

import android.media.AudioFormat
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService

class GanjiTtsService : TextToSpeechService() {
    @Volatile
    private var stopped = false

    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?): Int {
        val l = lang?.lowercase() ?: ""
        return if (l.isEmpty() || l == "fa" || l == "fas" || l == "per") {
            TextToSpeech.LANG_COUNTRY_AVAILABLE
        } else {
            TextToSpeech.LANG_NOT_SUPPORTED
        }
    }

    override fun onGetLanguage(): Array<String> = arrayOf("fas", "IRN", "")
    override fun onLoadLanguage(lang: String?, country: String?, variant: String?): Int = onIsLanguageAvailable(lang, country, variant)
    override fun onStop() { stopped = true }

    override fun onSynthesizeText(request: SynthesisRequest?, callback: SynthesisCallback?) {
        if (request == null || callback == null) return
        stopped = false
        try {
            TtsEngine.ensureInitialized(applicationContext)
            val text = request.charSequenceText?.toString().orEmpty()
            val sentences = TtsEngine.prepareSentences(applicationContext, text)
            if (sentences.isEmpty()) {
                callback.done()
                return
            }

            val prefs = getSharedPreferences("ganji_prefs", MODE_PRIVATE)
            val baseLength = prefs.getFloat("length_scale", 1.05f)
            val noiseScale = prefs.getFloat("noise_scale", 0.50f)
            val noiseW = prefs.getFloat("noise_w", 0.60f)
            val expressive = prefs.getBoolean("expressive_tone", true)

            val rate = request.speechRate.coerceIn(40, 250)
            val effectiveLength = (baseLength * (100f / rate)).coerceIn(0.45f, 2.2f)

            callback.start(TtsEngine.sampleRate, AudioFormat.ENCODING_PCM_16BIT, 1)
            val maxBuf = callback.maxBufferSize.coerceAtMost(4096)

            for ((chunk, punct) in sentences) {
                if (stopped) break
                val samples = TtsEngine.synthesizeChunk(
                    chunk, punct, noiseScale, effectiveLength, noiseW, expressive,
                    isStopped = { stopped }
                )
                if (stopped || samples.isEmpty()) break
                val pcm = TtsEngine.floatToPcm16(samples)
                var offset = 0
                while (offset < pcm.size && !stopped) {
                    val count = minOf(maxBuf, pcm.size - offset)
                    callback.audioAvailable(pcm, offset, count)
                    offset += count
                }
                if (!stopped) {
                    val pauseSec = TtsEngine.pauseForPunct(punct)
                    val silence = ByteArray((TtsEngine.sampleRate * pauseSec).toInt() * 2)
                    var sOff = 0
                    while (sOff < silence.size && !stopped) {
                        val count = minOf(maxBuf, silence.size - sOff)
                        callback.audioAvailable(silence, sOff, count)
                        sOff += count
                    }
                }
            }
            callback.done()
        } catch (e: Exception) {
            callback.error()
        }
    }
}
