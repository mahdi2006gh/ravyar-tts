package com.ganji.tts

import android.content.Context
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

object RavyarSynthesizer {
    private const val CILLA_SR = 24000
    private const val CLICK_MUTE_SAMPLES = 1680
    private const val FADE_IN_SAMPLES = 120
    @Volatile private var seedCounter = 1L
    private class PrefetchItem(val audio: FloatArray, val pauseSec: Float, val isEnd: Boolean = false)

    fun synthesize(
        context: Context,
        rawText: String,
        defaultLang: String,
        baseRate: Float,
        basePitch: Float,
        isStopped: () -> Boolean,
        onStart: (sampleRate: Int) -> Boolean,
        onAudioBytes: (bytes: ByteArray, length: Int) -> Boolean,
    ) {
        val appCtx = context.applicationContext
        val keyProcessed = KeyboardCharPronouncer.transform(rawText, defaultLang)
        val effectiveText = ReadingProcessor.process(appCtx, keyProcessed)

        val wantCilla = (RavyarPrefs.getActiveFaEngine(appCtx) == "cilla") && CillaStore.isReady(appCtx)
        val cillaLoaded = if (wantCilla) CillaStore.awaitLoaded(appCtx) else null
        val useCilla = (cillaLoaded != null)
        val autoEn = RavyarPrefs.isAutoSwitchEn(appCtx)
        val hasCustomEn = VoiceManager.hasCustomEnglishVoiceActive(appCtx)

        if (!useCilla) {
            TtsEngine.ensureInitialized(appCtx)
        }
        val useUnifiedBilingual = !useCilla && TtsEngine.isCurrentVoiceBilingual() && !hasCustomEn

        val runs: List<TextRun> = when {
            useUnifiedBilingual -> {
                // حالت دوزبانه‌ی یکپارچه‌ی لدا: بدون شکستن صوت و بدون پرش لحن
                EnglishEngine.ensureLexicon(appCtx)
                if (effectiveText.isBlank()) emptyList() else listOf(TextRun("fa", effectiveText))
            }
            autoEn && hasCustomEn -> {
                ScriptRouter.splitRuns(effectiveText, defaultLang = defaultLang)
            }
            defaultLang == "en" && hasCustomEn -> {
                listOf(TextRun("en", effectiveText))
            }
            else -> {
                if (effectiveText.isBlank()) emptyList() else listOf(TextRun("fa", effectiveText))
            }
        }

        val hasFa = runs.any { it.lang == "fa" }
        val hasEn = runs.any { it.lang == "en" } && hasCustomEn
        if (hasFa && !useCilla) TtsEngine.ensureInitialized(appCtx)
        if (hasEn) EnglishEngine.ensureInitialized(appCtx)

        val outSr = when {
            useCilla -> CILLA_SR
            hasFa -> TtsEngine.sampleRate
            hasEn -> EnglishEngine.currentSampleRate()
            else -> TtsEngine.sampleRate
        }
        if (!onStart(outSr)) return
        if (runs.isEmpty()) return

        val faPiperKey = RavyarPrefs.faPiperKey(VoiceManager.getActiveVoiceId(appCtx))
        val enPiperKey = RavyarPrefs.enPiperKey(VoiceManager.getActiveEnglishVoiceId(appCtx))

        val noiseScale = RavyarPrefs.getVoiceNoiseScale(appCtx, faPiperKey, TtsEngine.defaultNoiseScale())
        val expressive = RavyarPrefs.isExpressiveTone(appCtx)
        val matchLoudness = RavyarPrefs.isLoudnessMatch(appCtx)
        val sonicBuf = ByteArray(8192)

        fun streamWithVoiceParams(voiceKey: String, producer: ((FloatArray) -> Boolean) -> Unit): Boolean {
            val speed = (baseRate * RavyarPrefs.getVoiceSpeed(appCtx, voiceKey)).coerceIn(0.45f, 4.0f)
            val pitch = (basePitch * RavyarPrefs.getVoicePitch(appCtx, voiceKey)).coerceIn(0.5f, 2.0f)
            val useSonic = (abs(speed - 1.0f) > 0.03f) || (abs(pitch - 1.0f) > 0.03f)
            val sonic = if (useSonic) {
                Sonic(outSr, 1).apply { setSpeed(speed); setPitch(pitch) }
            } else null
            var ok = true
            producer { pcm ->
                if (isStopped() || !ok) return@producer false
                if (pcm.isEmpty()) return@producer true
                if (sonic != null) {
                    val shorts = AudioUtils.floatToShorts(pcm)
                    sonic.writeShortToStream(shorts, shorts.size)
                    while (true) {
                        val n = sonic.readBytesFromStream(sonicBuf, sonicBuf.size)
                        if (n <= 0) break
                        if (!onAudioBytes(sonicBuf, n)) { ok = false; return@producer false }
                    }
                    true
                } else {
                    val b = AudioUtils.pcm16(pcm)
                    if (!onAudioBytes(b, b.size)) { ok = false; false } else true
                }
            }
            if (ok && sonic != null && !isStopped()) {
                sonic.flushStream()
                while (true) {
                    val n = sonic.readBytesFromStream(sonicBuf, sonicBuf.size)
                    if (n <= 0) break
                    if (!onAudioBytes(sonicBuf, n)) { ok = false; break }
                }
            }
            return ok && !isStopped()
        }

        for ((runIdx, run) in runs.withIndex()) {
            if (isStopped()) break
            val cont = if (run.lang == "en" && hasCustomEn) {
                streamWithVoiceParams(enPiperKey) { push ->
                    EnglishEngine.synthesize(appCtx, run.text, isStopped) { wav, srcSr ->
                        val aligned = if (srcSr != outSr) AudioUtils.resampleLinear(wav, srcSr, outSr) else wav
                        push(aligned)
                    }
                }
            } else if (useCilla && cillaLoaded != null) {
                val chosenSpk = RavyarPrefs.getCillaSpeaker(appCtx)
                val speaker = if (chosenSpk in cillaLoaded.speakers) chosenSpk else cillaLoaded.defaultSpeaker
                val activeSpkKey = RavyarPrefs.faCillaKey(speaker)
                val dspProfile = if (RavyarNativeDsp.isLoaded()) RavyarNativeDsp.profileForSpeaker(speaker) else 0
                val chunks = CillaNormalizer.prepareChunks(appCtx, run.text, maxChars = 155)
                streamWithVoiceParams(activeSpkKey) { push ->
                    synchronized(cillaLoaded) {
                        if (cillaLoaded.isClosed) return@synchronized
                        cillaLoaded.tts.setLanguage("none")
                        cillaLoaded.tts.setTemperature(0.3f)
                        cillaLoaded.tts.setVoice(speaker)
                        for ((cIdx, chunk) in chunks.withIndex()) {
                            if (isStopped()) break
                            cillaLoaded.tts.setSeed(seedCounter++)
                            var dropped = 0
                            var faded = 0
                            var keepGoing = true
                            val dspHandle = if (dspProfile != 0) RavyarNativeDsp.nativeCreate(dspProfile) else 0L
                            try {
                                cillaLoaded.tts.speak(chunk) { rawFrame ->
                                    if (isStopped()) { keepGoing = false; return@speak false }
                                    if (rawFrame.isEmpty()) return@speak true
                                    var start = 0
                                    if (dropped < CLICK_MUTE_SAMPLES) {
                                        val skip = minOf(CLICK_MUTE_SAMPLES - dropped, rawFrame.size)
                                        dropped += skip; start = skip
                                    }
                                    if (start >= rawFrame.size) return@speak true
                                    val frame = if (start == 0) rawFrame.copyOf() else rawFrame.copyOfRange(start, rawFrame.size)
                                    if (faded < FADE_IN_SAMPLES) {
                                        val cnt = minOf(FADE_IN_SAMPLES - faded, frame.size)
                                        for (i in 0 until cnt) {
                                            frame[i] *= (faded + i).toFloat() / FADE_IN_SAMPLES.toFloat()
                                        }
                                        faded += cnt
                                    }
                                    val outFrame = if (dspHandle != 0L) {
                                        RavyarNativeDsp.nativeProcess(dspHandle, frame)
                                    } else {
                                        AudioUtils.normalizePeak(frame, 0.96f)
                                        frame
                                    }
                                    if (outFrame.isEmpty()) return@speak true
                                    keepGoing = push(outFrame)
                                    keepGoing
                                }
                                if (dspHandle != 0L && keepGoing && !isStopped()) {
                                    val tail = RavyarNativeDsp.nativeFlush(dspHandle)
                                    if (tail.isNotEmpty()) keepGoing = push(tail)
                                }
                            } finally {
                                if (dspHandle != 0L) RavyarNativeDsp.nativeDestroy(dspHandle)
                            }
                            if (!keepGoing || isStopped()) break
                            if (cIdx < chunks.lastIndex) {
                                if (!push(FloatArray(CILLA_SR * 120 / 1000))) break
                            }
                        }
                    }
                }
            } else {
                val sentences = TtsEngine.prepareSentences(appCtx, run.text)
                streamWithVoiceParams(faPiperKey) { push ->
                    if (sentences.size <= 1) {
                        for ((chunk, punct) in sentences) {
                            if (isStopped()) break
                            val (samples, chunkSr) = TtsEngine.synthesizeChunkWithRate(
                                chunk = chunk,
                                endPunct = punct,
                                noiseScale = noiseScale,
                                lengthScale = 1.0f,
                                noiseW = 0.70f,
                                expressiveTone = expressive,
                                matchLoudness = matchLoudness,
                                isStopped = isStopped
                            )
                            if (isStopped() || samples.isEmpty()) continue
                            val aligned = if (chunkSr != outSr) {
                                AudioUtils.resampleLinear(samples, chunkSr, outSr)
                            } else samples
                            if (!push(aligned)) break
                            val pauseSec = TtsEngine.pauseForPunct(punct)
                            if (pauseSec > 0.001f && !isStopped()) {
                                if (!push(FloatArray((outSr * pauseSec).toInt()))) break
                            }
                        }
                    } else {
                        // تولید موازی تکه‌های بعدی همزمان با پخش تکه‌ی فعلی (حداکثر ۲ تکه در صف برای کمترین رم)
                        val queue = ArrayBlockingQueue<PrefetchItem>(2)
                        val abort = AtomicBoolean(false)
                        val shouldStop: () -> Boolean = { isStopped() || abort.get() }
                        val producer = Thread({
                            try {
                                for ((chunk, punct) in sentences) {
                                    if (shouldStop()) break
                                    val (samples, chunkSr) = TtsEngine.synthesizeChunkWithRate(
                                        chunk = chunk,
                                        endPunct = punct,
                                        noiseScale = noiseScale,
                                        lengthScale = 1.0f,
                                        noiseW = 0.70f,
                                        expressiveTone = expressive,
                                        matchLoudness = matchLoudness,
                                        isStopped = shouldStop
                                    )
                                    if (shouldStop()) break
                                    if (samples.isEmpty()) continue
                                    val aligned = if (chunkSr != outSr) {
                                        AudioUtils.resampleLinear(samples, chunkSr, outSr)
                                    } else samples
                                    val item = PrefetchItem(aligned, TtsEngine.pauseForPunct(punct))
                                    while (!shouldStop()) {
                                        if (queue.offer(item, 40, TimeUnit.MILLISECONDS)) break
                                    }
                                }
                            } catch (t: Throwable) {
                                android.util.Log.e("RavyarTTS", "Prefetch synthesis failed", t)
                            } finally {
                                val endMarker = PrefetchItem(FloatArray(0), 0f, isEnd = true)
                                while (!queue.offer(endMarker, 40, TimeUnit.MILLISECONDS)) {
                                    if (abort.get() || isStopped()) {
                                        queue.clear()
                                        queue.offer(endMarker)
                                        break
                                    }
                                }
                            }
                        }, "RavyarPrefetch")
                        producer.start()
                        try {
                            while (!isStopped()) {
                                val item = queue.poll(40, TimeUnit.MILLISECONDS) ?: continue
                                if (item.isEnd) break
                                if (!push(item.audio)) {
                                    abort.set(true)
                                    break
                                }
                                if (item.pauseSec > 0.001f && !isStopped()) {
                                    if (!push(FloatArray((outSr * item.pauseSec).toInt()))) {
                                        abort.set(true)
                                        break
                                    }
                                }
                            }
                        } finally {
                            abort.set(true)
                            queue.clear()
                        }
                    }
                }
            }
            if (!cont || isStopped()) break
            if (runIdx < runs.lastIndex) {
                val gapBytes = ByteArray((outSr * 15 / 1000) * 2)
                if (!onAudioBytes(gapBytes, gapBytes.size)) break
            }
        }
    }
}
