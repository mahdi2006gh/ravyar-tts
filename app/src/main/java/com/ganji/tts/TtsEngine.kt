package com.ganji.tts

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.LruCache
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.tanh

object TtsEngine {
    private const val MODEL_ASSET_VERSION = 22
    private val lock = Any()
    @Volatile
    private var initialized = false

    private lateinit var env: OrtEnvironment
    private lateinit var encSession: OrtSession
    private lateinit var decSession: OrtSession
    private lateinit var ttsSession: OrtSession

    var sampleRate: Int = 22050
        private set
    private var stressBeforeOnset: Boolean = true
    private val r1ToEspeak = HashMap<String, String>()
    private val idMap = HashMap<String, Int>()
    private const val VOWELS = "aAeoiu"
    private val unstressedParticles = setOf("o", "va", "be", "ke", "az", "dar", "rA")

    // کش سریع برای G2P و عبارت‌های کوتاه تکراری (بسیار مؤثر در سرعت TalkBack)
    private val g2pCache = LruCache<String, String>(256)
    private val shortAudioCache = LruCache<String, FloatArray>(48)

    fun ensureInitialized(context: Context) {
        if (initialized) return
        synchronized(lock) {
            if (initialized) return
            val appCtx = context.applicationContext
            val cfgText = appCtx.assets.open("ganji_config.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            val cfg = JSONObject(cfgText)
            sampleRate = cfg.getInt("sample_rate")
            stressBeforeOnset = cfg.getBoolean("stress_before_onset")

            val r1Obj = cfg.getJSONObject("r1_to_espeak")
            r1ToEspeak.clear()
            for (key in r1Obj.keys()) r1ToEspeak[key] = r1Obj.getString(key)

            val idObj = cfg.getJSONObject("phoneme_id_map")
            idMap.clear()
            for (key in idObj.keys()) idMap[key] = idObj.getInt(key)

            val prefs = appCtx.getSharedPreferences("ganji_engine_meta", Context.MODE_PRIVATE)
            val forceExtract = prefs.getInt("asset_ver", 0) != MODEL_ASSET_VERSION

            val encFile = extractAssetIfNeeded(appCtx, "g2p_encoder.onnx", forceExtract)
            val decFile = extractAssetIfNeeded(appCtx, "g2p_decoder.onnx", forceExtract)
            val ttsFile = extractAssetIfNeeded(appCtx, "fa_IR-ganji_adabi-medium.onnx", forceExtract)

            if (forceExtract) {
                prefs.edit().putInt("asset_ver", MODEL_ASSET_VERSION).apply()
            }

            env = OrtEnvironment.getEnvironment()
            val cores = Runtime.getRuntime().availableProcessors()
            val ttsThreads = (cores / 2).coerceIn(2, 4)

            val g2pOpts = OrtSession.SessionOptions().apply {
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
                setIntraOpNumThreads(2)
                setInterOpNumThreads(1)
                
            }
            val ttsOpts = OrtSession.SessionOptions().apply {
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
                setIntraOpNumThreads(ttsThreads)
                setInterOpNumThreads(1)
                
            }

            encSession = env.createSession(encFile.absolutePath, g2pOpts)
            decSession = env.createSession(decFile.absolutePath, g2pOpts)
            ttsSession = env.createSession(ttsFile.absolutePath, ttsOpts)
            initialized = true
        }
    }

    private fun extractAssetIfNeeded(context: Context, assetName: String, force: Boolean): File {
        val outFile = File(context.filesDir, assetName)
        if (force || !outFile.exists() || outFile.length() == 0L) {
            val tmpFile = File(context.filesDir, "$assetName.tmp")
            context.assets.open(assetName).use { input ->
                FileOutputStream(tmpFile).use { output -> input.copyTo(output, bufferSize = 65536) }
            }
            if (outFile.exists()) outFile.delete()
            tmpFile.renameTo(outFile)
        }
        return outFile
    }

    fun prepareSentences(context: Context, rawText: String): List<Pair<String, String>> {
        val preFixed = rawText.replace('ي', 'ی').replace('ك', 'ک')
        val withDict = CustomDictionary.apply(context, preFixed)
        val normalized = PersianNormalizer.normalize(withDict)

        val rawParts = Regex("[^.,!?;:…\\n]+(?:\\?!|[.,!?;:…])?").findAll(normalized)
            .map { it.value.trim() }
            .filter { it.isNotEmpty() }
            .toList()

        val result = ArrayList<Pair<String, String>>()
        for (part in rawParts) {
            val endPunct: String
            val clean: String
            when {
                part.endsWith("?!") -> { endPunct = "?!"; clean = part.dropLast(2).trim() }
                part.last() in ".,!?;:…" -> { endPunct = part.last().toString(); clean = part.dropLast(1).trim() }
                else -> { endPunct = "."; clean = part }
            }
            if (clean.none { it.isLetter() }) continue

            if (clean.length <= 95) {
                result.add(clean to endPunct)
            } else {
                val words = clean.split(Regex("\\s+"))
                val buf = StringBuilder()
                for (w in words) {
                    if (buf.length + w.length + 1 > 90 && buf.isNotEmpty()) {
                        result.add(buf.toString().trim() to ",")
                        buf.clear()
                    }
                    buf.append(w).append(' ')
                }
                if (buf.isNotEmpty()) result.add(buf.toString().trim() to endPunct)
            }
        }
        return result
    }

    private fun runG2P(chunk: String, isStopped: () -> Boolean): String {
        g2pCache.get(chunk)?.let { return it }
        if (isStopped()) return ""

        val utf8 = chunk.toByteArray(Charsets.UTF_8)
        val inArr = LongArray(utf8.size + 1)
        for (i in utf8.indices) inArr[i] = (utf8[i].toInt() and 0xFF) + 3L
        inArr[utf8.size] = 1L
        val attnArr = LongArray(inArr.size) { 1L }
        val maxSteps = (chunk.length * 3 + 16).coerceIn(28, 220)

        OnnxTensor.createTensor(env, LongBuffer.wrap(inArr), longArrayOf(1L, inArr.size.toLong())).use { inTensor ->
            OnnxTensor.createTensor(env, LongBuffer.wrap(attnArr), longArrayOf(1L, attnArr.size.toLong())).use { attnTensor ->
                encSession.run(mapOf("input_ids" to inTensor, "attention_mask" to attnTensor)).use { encRes ->
                    val ehTensor = encRes.get(0) as OnnxTensor
                    val outIds = ArrayList<Long>(64)
                    outIds.add(0L)
                    for (step in 0 until maxSteps) {
                        if (isStopped()) return ""
                        val decArr = LongArray(outIds.size) { outIds[it] }
                        OnnxTensor.createTensor(env, LongBuffer.wrap(decArr), longArrayOf(1L, decArr.size.toLong())).use { decIn ->
                            decSession.run(
                                mapOf(
                                    "decoder_input_ids" to decIn,
                                    "encoder_hidden_states" to ehTensor,
                                    "encoder_attention_mask" to attnTensor
                                )
                            ).use { decRes ->
                                val logitsTensor = decRes.get(0) as OnnxTensor
                                val shape = logitsTensor.info.shape
                                val seqLen = shape[1].toInt()
                                val vocab = shape[2].toInt()
                                val fb = logitsTensor.floatBuffer
                                val offset = (seqLen - 1) * vocab
                                var bestIdx = 0
                                var bestVal = Float.NEGATIVE_INFINITY
                                for (v in 0 until vocab) {
                                    val score = fb.get(offset + v)
                                    if (score > bestVal) {
                                        bestVal = score
                                        bestIdx = v
                                    }
                                }
                                if (bestIdx == 1) {
                                    val decoded = decodeBytes(outIds)
                                    if (decoded.isNotEmpty()) g2pCache.put(chunk, decoded)
                                    return decoded
                                }
                                outIds.add(bestIdx.toLong())
                            }
                        }
                    }
                    val decoded = decodeBytes(outIds)
                    if (decoded.isNotEmpty()) g2pCache.put(chunk, decoded)
                    return decoded
                }
            }
        }
    }

    private fun decodeBytes(ids: List<Long>): String {
        val list = ArrayList<Byte>(ids.size)
        for (i in 1 until ids.size) {
            val v = ids[i].toInt()
            if (v in 3..258) list.add((v - 3).toByte())
        }
        return String(ByteArray(list.size) { list[it] }, Charsets.UTF_8).trim()
    }

    private fun repr1ToIds(repr1: String, endPunct: String): LongArray {
        val wordsIpa = ArrayList<String>()
        val oSound = r1ToEspeak["o"] ?: "o"
        val iSound = r1ToEspeak["i"] ?: "i"
        val ySound = r1ToEspeak["y"] ?: "j"

        for (rw in repr1.split(Regex("\\s+"))) {
            if (rw.isEmpty()) continue

            val bareRw = rw.removePrefix("?").replace("-", "")
            if (bareRw == "o" && wordsIpa.isNotEmpty()) {
                val prev = wordsIpa.last()
                val connector = if (prev.endsWith(iSound) || prev.endsWith("i")) ySound + oSound else oSound
                wordsIpa[wordsIpa.lastIndex] = prev + connector
                continue
            }

            var stem: String
            val ez: String
            when {
                rw.endsWith("-ye") -> { stem = rw.dropLast(3); ez = "ye" }
                rw.endsWith("-e") -> { stem = rw.dropLast(2); ez = "e" }
                rw.endsWith("-yo") -> { stem = rw.dropLast(3); ez = "yo" }
                rw.endsWith("-vo") -> { stem = rw.dropLast(3); ez = "vo" }
                rw.endsWith("-o") -> { stem = rw.dropLast(2); ez = "o" }
                else -> { stem = rw; ez = "" }
            }
            stem = stem.replace("-", "")
            if (stem.length >= 2 && stem[0] == '?' && stem[1] in VOWELS) stem = stem.substring(1)

            val units = ArrayList<Pair<String, Boolean>>()
            for (ch in stem) {
                val mapped = r1ToEspeak[ch.toString()]
                if (mapped != null) units.add(mapped to (ch in VOWELS))
            }

            val skipStress = (ez.isEmpty() && stem in unstressedParticles)
            if (!skipStress) {
                for (idx in units.size - 1 downTo 0) {
                    if (units[idx].second) {
                        val insPos = if (stressBeforeOnset && idx > 0 && !units[idx - 1].second) idx - 1 else idx
                        units.add(insPos, "ˈ" to false)
                        break
                    }
                }
            }

            for (ch in ez) {
                val mapped = r1ToEspeak[ch.toString()]
                if (mapped != null) units.add(mapped to false)
            }
            val w = buildString { for (u in units) append(u.first) }
            if (w.isNotEmpty()) wordsIpa.add(w)
        }

        val vitsPunct = when (endPunct) {
            "?!" -> "?"
            "…" -> ","
            else -> endPunct
        }
        val ipaStr = wordsIpa.joinToString(" ") + vitsPunct
        val ids = ArrayList<Long>(ipaStr.length * 2 + 4)
        ids.add((idMap["^"] ?: 1).toLong())
        ids.add(0L)
        for (ch in ipaStr) {
            val id = idMap[ch.toString()]
            if (id != null) {
                ids.add(id.toLong())
                ids.add(0L)
            }
        }
        ids.add((idMap["\$"] ?: 2).toLong())
        return ids.toLongArray()
    }

    fun synthesizeChunk(
        chunk: String,
        endPunct: String,
        noiseScale: Float = 0.50f,
        lengthScale: Float = 1.05f,
        noiseW: Float = 0.60f,
        expressiveTone: Boolean = true,
        isStopped: () -> Boolean = { false }
    ): FloatArray {
        val cacheable = chunk.length <= 32
        val cacheKey = if (cacheable) "$chunk|$endPunct|$noiseScale|$lengthScale|$noiseW|$expressiveTone" else ""
        if (cacheable) {
            shortAudioCache.get(cacheKey)?.let { return it }
        }

        synchronized(lock) {
            if (isStopped()) return FloatArray(0)
            val repr1 = runG2P(chunk, isStopped)
            if (repr1.isEmpty() || isStopped()) return FloatArray(0)
            val ids = repr1ToIds(repr1, endPunct)

            var ns = noiseScale
            var ls = lengthScale
            var nw = noiseW
            if (expressiveTone) {
                when (endPunct) {
                    "?" -> {
                        ns = (noiseScale + 0.10f).coerceAtMost(0.75f)
                        nw = (noiseW + 0.12f).coerceAtMost(0.85f)
                        ls = (lengthScale * 0.98f).coerceAtLeast(0.55f)
                    }
                    "!" -> {
                        ns = (noiseScale + 0.14f).coerceAtMost(0.78f)
                        nw = (noiseW + 0.15f).coerceAtMost(0.88f)
                        ls = (lengthScale * 0.93f).coerceAtLeast(0.55f)
                    }
                    "?!" -> {
                        ns = (noiseScale + 0.15f).coerceAtMost(0.80f)
                        nw = (noiseW + 0.15f).coerceAtMost(0.88f)
                        ls = (lengthScale * 0.94f).coerceAtLeast(0.55f)
                    }
                    "…" -> {
                        ls = (lengthScale * 1.08f).coerceAtMost(1.80f)
                    }
                }
            }

            val lenArr = longArrayOf(ids.size.toLong())
            val scalesArr = floatArrayOf(ns, ls, nw)

            val rawWav = OnnxTensor.createTensor(env, LongBuffer.wrap(ids), longArrayOf(1L, ids.size.toLong())).use { tIn ->
                OnnxTensor.createTensor(env, LongBuffer.wrap(lenArr), longArrayOf(1L)).use { tLen ->
                    OnnxTensor.createTensor(env, FloatBuffer.wrap(scalesArr), longArrayOf(3L)).use { tScales ->
                        ttsSession.run(
                            mapOf("input" to tIn, "input_lengths" to tLen, "scales" to tScales)
                        ).use { res ->
                            val fb = (res.get(0) as OnnxTensor).floatBuffer
                            FloatArray(fb.remaining()).also { fb.get(it) }
                        }
                    }
                }
            }

            val finalWav = if (expressiveTone) applyExpressiveContour(rawWav, endPunct) else rawWav
            if (cacheable && finalWav.isNotEmpty()) {
                shortAudioCache.put(cacheKey, finalWav)
            }
            return finalWav
        }
    }

    private fun applyExpressiveContour(samples: FloatArray, punct: String): FloatArray {
        if (samples.size < 1200) return samples
        return when (punct) {
            "?" -> shapePitchContour(samples, baseRate = 1.00f, endRate = 1.15f, tailSec = 0.34f, gain = 1.04f)
            "!" -> shapePitchContour(samples, baseRate = 1.05f, endRate = 1.00f, tailSec = 0.28f, gain = 1.16f)
            "?!" -> shapePitchContour(samples, baseRate = 1.03f, endRate = 1.18f, tailSec = 0.36f, gain = 1.14f)
            else -> samples
        }
    }

    private fun shapePitchContour(
        samples: FloatArray,
        baseRate: Float,
        endRate: Float,
        tailSec: Float,
        gain: Float
    ): FloatArray {
        var speechEnd = samples.lastIndex
        while (speechEnd > 800 && abs(samples[speechEnd]) < 0.012f) speechEnd--
        speechEnd = (speechEnd + (sampleRate * 0.04f).toInt()).coerceAtMost(samples.lastIndex)
        if (speechEnd < 1000) return samples

        val tailLen = minOf((sampleRate * tailSec).toInt(), (speechEnd * 0.38f).toInt()).coerceAtLeast(400)
        val tailStart = (speechEnd - tailLen).coerceAtLeast(0)

        val out = ArrayList<Float>(samples.size)
        var pos = 0.0
        val maxIdx = samples.lastIndex - 1

        while (pos < maxIdx) {
            val i0 = pos.toInt()
            val frac = (pos - i0).toFloat()
            var v = samples[i0] * (1f - frac) + samples[i0 + 1] * frac
            v *= gain
            if (abs(v) > 0.85f) {
                v = sign(v) * (0.85f + 0.13f * tanh(((abs(v) - 0.85f) * 3.0).toDouble()).toFloat())
            }
            out.add(v)

            val step = when {
                pos < tailStart -> baseRate.toDouble()
                pos <= speechEnd -> {
                    val t = ((pos - tailStart) / tailLen.toDouble()).coerceIn(0.0, 1.0)
                    val smooth = t * t * (3.0 - 2.0 * t)
                    baseRate + (endRate - baseRate) * smooth
                }
                else -> 1.0
            }
            pos += step
        }

        val res = FloatArray(out.size)
        for (i in out.indices) res[i] = out[i]
        return res
    }

    fun pauseForPunct(punct: String): Float = when (punct) {
        "," -> 0.14f
        ";", ":" -> 0.22f
        "…" -> 0.45f
        "?", "!", "?!" -> 0.34f
        else -> 0.28f
    }

    fun floatToPcm16(samples: FloatArray): ByteArray {
        var peak = 0f
        for (s in samples) {
            val a = abs(s)
            if (a > peak) peak = a
        }
        val gain = if (peak > 0.98f) 0.98f / peak else 1.0f
        val out = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val v = (samples[i] * gain * 32767f).toInt().coerceIn(-32768, 32767)
            out[i * 2] = (v and 0xFF).toByte()
            out[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        return out
    }

    fun createWavHeader(pcmByteCount: Int, sampleRate: Int): ByteArray {
        val totalDataLen = pcmByteCount + 36
        val byteRate = sampleRate * 2
        return byteArrayOf(
            'R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(),
            (totalDataLen and 0xff).toByte(), ((totalDataLen shr 8) and 0xff).toByte(),
            ((totalDataLen shr 16) and 0xff).toByte(), ((totalDataLen shr 24) and 0xff).toByte(),
            'W'.code.toByte(), 'A'.code.toByte(), 'V'.code.toByte(), 'E'.code.toByte(),
            'f'.code.toByte(), 'm'.code.toByte(), 't'.code.toByte(), ' '.code.toByte(),
            16, 0, 0, 0, 1, 0, 1, 0,
            (sampleRate and 0xff).toByte(), ((sampleRate shr 8) and 0xff).toByte(),
            ((sampleRate shr 16) and 0xff).toByte(), ((sampleRate shr 24) and 0xff).toByte(),
            (byteRate and 0xff).toByte(), ((byteRate shr 8) and 0xff).toByte(),
            ((byteRate shr 16) and 0xff).toByte(), ((byteRate shr 24) and 0xff).toByte(),
            2, 0, 16, 0,
            'd'.code.toByte(), 'a'.code.toByte(), 't'.code.toByte(), 'a'.code.toByte(),
            (pcmByteCount and 0xff).toByte(), ((pcmByteCount shr 8) and 0xff).toByte(),
            ((pcmByteCount shr 16) and 0xff).toByte(), ((pcmByteCount shr 24) and 0xff).toByte()
        )
    }
}
