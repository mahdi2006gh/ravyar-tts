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
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.sqrt
import kotlin.math.tanh

object TtsEngine {
    private val _PRE_RE_1 = Regex("(?<=[\\u0600-\\u06FF])(?=[A-Za-z])")
    private val _PRE_RE_2 = Regex("(?<=[A-Za-z])(?=[\\u0600-\\u06FF])")
    private val _PRE_RE_3 = Regex("\\n{2,}")
    private val _PRE_RE_4 = Regex("(?<![.!?…:;\\n])\\n")
    private val _PRE_RE_5 = Regex("[ \\t]+")
    private val _PRE_RE_6 = Regex("""(?:[^.!?…\n]|(?<=\d)\.(?=\d))+(?:\?!|[.!?…])?""")
    private val _PRE_RE_7 = Regex("\\s+")
    private const val MODEL_ASSET_VERSION = 30
    private const val BUILTIN_MODEL_ASSET = "fa_IR-leda-bilingual.onnx"
    private const val BUILTIN_CONFIG_ASSET = "leda_config.json"
    private val lock = Any()
    @Volatile private var initialized = false
    @Volatile private var activeVoiceId: String = ""
    @Volatile private var appContext: Context? = null

    private lateinit var env: OrtEnvironment
    private lateinit var encSession: OrtSession
    private lateinit var decSession: OrtSession
    private lateinit var ttsSession: OrtSession

    @Volatile var sampleRate: Int = 22050
        private set

    // تنظیمات پایه‌ی مانا (برای سازگاری کامل با صداهای قدیمی واردشده توسط کاربر)
    private var manaBaseSampleRate: Int = 22050
    private var manaBaseStressBeforeOnset: Boolean = true
    private val manaR1Map = HashMap<String, String>()
    private val manaIdMap = HashMap<String, Int>()

    // تنظیمات فعال صدای کنونی
    @Volatile private var activePhonemeStyle: String = "leda"
    @Volatile private var activeBilingual: Boolean = true
    @Volatile private var activeNativeProsody: Boolean = true
    @Volatile private var activeDefaultNoiseScale: Float = 0.600f
    @Volatile private var activeDefaultLengthScale: Float = 1.00f
    @Volatile private var activeDefaultNoiseW: Float = 0.70f
    @Volatile private var hasPadAfterEos: Boolean = false
    @Volatile private var hasSid: Boolean = false
    private var stressBeforeOnset: Boolean = false
    private val r1Map = HashMap<String, String>()
    private val idMap = HashMap<String, Int>()

    private const val VOWELS = "aAeoiu"
    private val unstressedParticles = setOf("o", "va", "be", "ke", "az", "dar", "rA")
    private val g2pCache = LruCache<String, String>(256)
    private val shortAudioCache = LruCache<String, FloatArray>(24)
    @Volatile private var vitsRunCount = 0
    private val runConfigMethod: java.lang.reflect.Method? by lazy {
        val cls = OrtSession.RunOptions::class.java
        try {
            cls.getMethod("addRunConfigEntry", String::class.java, String::class.java)
        } catch (_: Exception) {
            try { cls.getMethod("addConfigEntry", String::class.java, String::class.java) } catch (_: Exception) { null }
        }
    }

    fun trimMemory() {
        shortAudioCache.evictAll()
        g2pCache.trimToSize(64)
    }

    // کلمات فارسی خنثی و مختوم به صامت برای حفظ دقیق کسره اضافه قبل و بعد از واژه‌های انگلیسی
    private val PLACEHOLDER_POOL = listOf(
        "کالبد" to "kAlbod",
        "پیکر" to "peykar",
        "تندیس" to "tandis",
        "چیدمان" to "CidemAn",
        "بنیان" to "bonyAn",
        "نمودار" to "nemudAr",
        "ساختار" to "sAxtAr",
        "رهیافت" to "rahyAft",
    )

    private val EN_SPAN_RE = Regex("""[A-Za-z][A-Za-z0-9'\-]*(?:[./+#-][A-Za-z0-9]+)*(?:\s+[A-Za-z][A-Za-z0-9'\-]*(?:[./+#-][A-Za-z0-9]+)*)*""")
    private val IPA_VOWELS = setOf('a', 'e', 'i', 'o', 'u', 'æ', 'ɑ', 'ɒ', 'ɔ', 'ə', 'ɚ', 'ɛ', 'ɜ', 'ɪ', 'ʊ', 'ʌ', 'y')

    fun isCurrentVoiceBilingual(): Boolean = activeBilingual
    fun defaultNoiseScale(): Float = activeDefaultNoiseScale

    private fun makeTtsOptions(): OrtSession.SessionOptions {
        val cores = Runtime.getRuntime().availableProcessors()
        // روی چیپ‌های ۸ هسته‌ای big.LITTLE (مثل SD870 و SD680)، سقف ۳ نخ همه‌ی کارها را روی هسته‌های Big نگه می‌دارد
        val ttsThreads = if (cores >= 8) 3 else 2
        return OrtSession.SessionOptions().apply {
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
            setIntraOpNumThreads(ttsThreads)
            setInterOpNumThreads(1)
            setMemoryPatternOptimization(false)
            try {
                addConfigEntry("session.intra_op.allow_spinning", "1")
                addConfigEntry("session.inter_op.allow_spinning", "0")
                addConfigEntry("session.set_denormal_as_zero", "1")
                addConfigEntry("session.enable_mem_reuse", "1")
            } catch (_: Exception) {}
        }
    }

    fun ensureInitialized(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
        val wantedVoice = VoiceManager.getActiveVoiceId(appCtx)
        if (initialized && activeVoiceId == wantedVoice) return
        synchronized(lock) {
            if (!initialized) {
                PersianFastLexicon.loadFromAssets(appCtx)
                EmojiDictionary.loadFromAssets(appCtx)
                val manaCfgText = appCtx.assets.open("ganji_config.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
                val manaCfg = JSONObject(manaCfgText)
                manaBaseSampleRate = manaCfg.getInt("sample_rate")
                manaBaseStressBeforeOnset = manaCfg.optBoolean("stress_before_onset", true)
                manaR1Map.clear()
                val r1Obj = manaCfg.getJSONObject("r1_to_espeak")
                for (key in r1Obj.keys()) manaR1Map[key] = r1Obj.getString(key)
                manaIdMap.clear()
                val idObj = manaCfg.getJSONObject("phoneme_id_map")
                for (key in idObj.keys()) manaIdMap[key] = idObj.getInt(key)

                val prefs = appCtx.getSharedPreferences("ganji_engine_meta", Context.MODE_PRIVATE)
                val forceExtract = prefs.getInt("asset_ver", 0) != MODEL_ASSET_VERSION

                val encFile = extractAssetIfNeeded(appCtx, "g2p_encoder.onnx", forceExtract)
                val decFile = extractAssetIfNeeded(appCtx, "g2p_decoder.onnx", forceExtract)
                extractAssetIfNeeded(appCtx, BUILTIN_MODEL_ASSET, forceExtract)

                // پاک‌سازی فایل‌های قدیمی نسخه‌های قبل برای آزادسازی حافظه گوشی
                File(appCtx.filesDir, "fa_IR-ganji_adabi-medium.onnx").delete()
                File(appCtx.filesDir, "fa_IR-mana-medium.onnx").delete()

                if (forceExtract) {
                    prefs.edit().putInt("asset_ver", MODEL_ASSET_VERSION).apply()
                }

                env = OrtEnvironment.getEnvironment()
                val g2pOpts = OrtSession.SessionOptions().apply {
                    setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                    setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
                    setIntraOpNumThreads(1)
                    setInterOpNumThreads(1)
                    setMemoryPatternOptimization(false)
                    try {
                        addConfigEntry("session.intra_op.allow_spinning", "0")
                        addConfigEntry("session.inter_op.allow_spinning", "0")
                        addConfigEntry("session.set_denormal_as_zero", "1")
                        addConfigEntry("session.enable_mem_reuse", "1")
                    } catch (_: Exception) {}
                }
                try {
                    val tmpEnc = env.createSession(encFile.absolutePath, g2pOpts)
                    val tmpDec = try {
                        env.createSession(decFile.absolutePath, g2pOpts)
                    } catch (e: Throwable) {
                        try { tmpEnc.close() } catch (_: Exception) {}
                        throw e
                    }
                    encSession = tmpEnc
                    decSession = tmpDec
                } finally {
                    try { g2pOpts.close() } catch (_: Exception) {}
                }
                initialized = true
            }

            val currentWanted = VoiceManager.getActiveVoiceId(appCtx)
            if (activeVoiceId != currentWanted) {
                try {
                    loadVoiceLocked(appCtx, currentWanted)
                } catch (e: Exception) {
                    if (currentWanted != VoiceManager.BUILTIN_ID) {
                        VoiceManager.setActiveVoice(appCtx, VoiceManager.BUILTIN_ID)
                        loadVoiceLocked(appCtx, VoiceManager.BUILTIN_ID)
                    } else {
                        throw e
                    }
                }
            }
        }
    }

    fun switchVoice(context: Context, voiceId: String) {
        val appCtx = context.applicationContext
        ensureInitialized(appCtx)
        synchronized(lock) {
            loadVoiceLocked(appCtx, voiceId)
            VoiceManager.setActiveVoice(appCtx, voiceId)
        }
    }

    private fun parsePhonemeIdMap(pm: JSONObject): HashMap<String, Int> {
        val out = HashMap<String, Int>(pm.length() * 2)
        for (k in pm.keys()) {
            val arr = pm.optJSONArray(k)
            out[k] = if (arr != null && arr.length() > 0) arr.optInt(0) else pm.optInt(k)
        }
        return out
    }

    private fun loadVoiceLocked(appCtx: Context, voiceId: String) {
        val isBuiltinLeda = (voiceId == VoiceManager.BUILTIN_ID)
        val modelFile = if (isBuiltinLeda) {
            File(appCtx.filesDir, BUILTIN_MODEL_ASSET)
        } else {
            VoiceManager.getModelFile(appCtx, voiceId)
        }
        if (!modelFile.exists() || modelFile.length() == 0L) {
            throw IllegalStateException("فایل مدل صوتی پیدا نشد")
        }

        val cfgObj: JSONObject? = if (isBuiltinLeda) {
            JSONObject(appCtx.assets.open(BUILTIN_CONFIG_ASSET).bufferedReader(Charsets.UTF_8).use { it.readText() })
        } else {
            val cfgFile = VoiceManager.getConfigFile(appCtx, voiceId)
            if (cfgFile.isFile) {
                try { JSONObject(cfgFile.readText(Charsets.UTF_8)) } catch (_: Exception) { null }
            } else null
        }

        val isLedaStyle = isBuiltinLeda || (
            cfgObj != null && (
                cfgObj.optString("phoneme_style", "").equals("leda", ignoreCase = true) ||
                    cfgObj.optBoolean("bilingual", false)
            )
        )

        val newSr = cfgObj?.let {
            it.optInt("sample_rate", it.optJSONObject("audio")?.optInt("sample_rate", manaBaseSampleRate) ?: manaBaseSampleRate)
        } ?: manaBaseSampleRate

        val newStress = cfgObj?.optBoolean("stress_before_onset", !isLedaStyle && manaBaseStressBeforeOnset)
            ?: (!isLedaStyle && manaBaseStressBeforeOnset)

        val newPadAfterEos = cfgObj?.optBoolean("has_pad_after_eos", false) ?: false
        val newBilingual = isBuiltinLeda || (cfgObj?.optBoolean("bilingual", false) ?: false)
        val newNativeProsody = isLedaStyle || (cfgObj?.optBoolean("native_prosody", false) ?: false)

        val infObj = cfgObj?.optJSONObject("inference")
        val newDefNs = (infObj?.optDouble("noise_scale", if (isLedaStyle) 0.600 else 0.50)
            ?: if (isLedaStyle) 0.600 else 0.50).toFloat()
        val newDefLs = (infObj?.optDouble("length_scale", 1.00) ?: 1.00).toFloat()
        val newDefNw = (infObj?.optDouble("noise_w", if (isLedaStyle) 0.80 else 0.60)
            ?: if (isLedaStyle) 0.80 else 0.60).toFloat()

        val newR1Map = HashMap<String, String>()
        val cfgR1 = cfgObj?.optJSONObject("r1_to_espeak")
        if (cfgR1 != null && cfgR1.length() > 0) {
            for (k in cfgR1.keys()) newR1Map[k] = cfgR1.getString(k)
        } else if (isLedaStyle) {
            val ledaDefaultCfg = JSONObject(appCtx.assets.open(BUILTIN_CONFIG_ASSET).bufferedReader(Charsets.UTF_8).use { it.readText() })
            val lr1 = ledaDefaultCfg.getJSONObject("r1_to_espeak")
            for (k in lr1.keys()) newR1Map[k] = lr1.getString(k)
        } else {
            newR1Map.putAll(manaR1Map)
        }

        val pmObj = cfgObj?.optJSONObject("phoneme_id_map")
        val newIdMap = if (pmObj != null && pmObj.length() > 0) {
            parsePhonemeIdMap(pmObj)
        } else {
            HashMap(manaIdMap)
        }

        val ttsOpts = makeTtsOptions()
        val newSession = try {
            env.createSession(modelFile.absolutePath, ttsOpts)
        } finally {
            try { ttsOpts.close() } catch (_: Exception) {}
        }
        val newHasSid = newSession.inputNames.contains("sid")
        val oldSession = if (::ttsSession.isInitialized) ttsSession else null
        ttsSession = newSession
        hasSid = newHasSid
        sampleRate = newSr
        stressBeforeOnset = newStress
        hasPadAfterEos = newPadAfterEos
        activePhonemeStyle = if (isLedaStyle) "leda" else "mana"
        activeBilingual = newBilingual
        activeNativeProsody = newNativeProsody
        activeDefaultNoiseScale = newDefNs
        activeDefaultLengthScale = newDefLs
        activeDefaultNoiseW = newDefNw
        r1Map.clear(); r1Map.putAll(newR1Map)
        idMap.clear(); idMap.putAll(newIdMap)
        activeVoiceId = voiceId
        shortAudioCache.evictAll()
        try { oldSession?.close() } catch (_: Exception) {}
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

    private val splitConnectors = setOf(
        "اما", "ولی", "زیرا", "چون", "بنابراین", "همچنین", "یا", "که", "تا", "و"
    )

    private fun hasPersianLetters(text: String): Boolean =
        text.any { it in '\u0600'..'\u06FF' || it in '\u0750'..'\u077F' || it in '\uFB50'..'\uFDFF' || it in '\uFE70'..'\uFEFF' }

    private fun hasLatinLetters(text: String): Boolean =
        text.any { it in 'A'..'Z' || it in 'a'..'z' }

    fun prepareSentences(context: Context, rawText: String): List<Pair<String, String>> {
        val preFixed = rawText.replace("\r\n", "\n").replace('\r', '\n')
            .replace('ي', 'ی').replace('ك', 'ک')
        val withDict = CustomDictionary.apply(context, preFixed)

        // جداسازی خودکار کلمات چسبیده‌ی فارسی و انگلیسی (مثل «برنامهAndroid» یا «گوشیA57» یا «iOSو»)
        val scriptSeparated = withDict
            .replace(_PRE_RE_1, " ")
            .replace(_PRE_RE_2, " ")

        // اگر متن کاملاً انگلیسی باشد (در حالت صدای دوزبانه‌ی لدا)، نرمالایزر اعداد فارسی اجرا نشود
        val pureEnglish = activeBilingual && !hasPersianLetters(scriptSeparated) && hasLatinLetters(scriptSeparated)
        // جمع‌کردن خط‌شکنی‌های تکی وسط پاراگراف (ایده‌ی pokka-ava) و حفظ خط خالی به‌عنوان پایان پاراگراف
        val normalized = (if (pureEnglish) scriptSeparated else PersianNormalizer.normalize(scriptSeparated))
            .replace('،', ',').replace('؛', ';').replace('؟', '?')
            .replace(_PRE_RE_3, "\u0000PARA\u0000")
            .replace(_PRE_RE_4, " ")
            .replace("\u0000PARA\u0000", "\n")
            .replace(_PRE_RE_5, " ")

        // برش اصلی فقط روی پایان واقعی جمله؛ ویرگول و نقطه‌ویرگول داخل جمله حفظ می‌شوند تا لحن پیوسته بماند
        val rawParts = _PRE_RE_6.findAll(normalized)
            .map { it.value.trim() }
            .filter { it.isNotEmpty() }
            .toList()

        val result = ArrayList<Pair<String, String>>()
        for (part in rawParts) {
            val endPunct: String
            val clean: String
            when {
                part.endsWith("?!") -> { endPunct = "?!"; clean = part.dropLast(2).trim() }
                part.last() in ".!?…" -> { endPunct = part.last().toString(); clean = part.dropLast(1).trim() }
                part.last() in ",;:" -> { endPunct = part.last().toString(); clean = part.dropLast(1).trim() }
                else -> { endPunct = "."; clean = part }
            }
            if (clean.none { it.isLetter() || it.isDigit() }) continue

            val baseMax = if (pureEnglish) 175 else 135
            val firstMax = if (pureEnglish) 115 else 85
            val effectiveMax = if (result.isEmpty()) firstMax else baseMax
            if (clean.length <= effectiveMax) {
                result.add(clean to endPunct)
            } else {
                val words = clean.split(_PRE_RE_7).filter { it.isNotEmpty() }
                val buf = StringBuilder()
                for (i in words.indices) {
                    val w = words[i]
                    val remLen = words.drop(i).sumOf { it.length + 1 }
                    val isFirst = result.isEmpty()
                    val curMax = if (isFirst) firstMax else baseMax
                    val minNat = if (isFirst) 44 else 80
                    val minComma = if (isFirst) 34 else 68
                    val naturalCut = !pureEnglish && buf.length >= minNat && w in splitConnectors && remLen >= 26
                    val hardCut = buf.length + w.length + 1 > (curMax - 6) && buf.isNotEmpty() && remLen >= 22
                    if (naturalCut || hardCut) {
                        val piece = buf.toString().trim()
                        if (piece.isNotEmpty()) {
                            val lastCh = piece.last()
                            if (lastCh in ",;:") {
                                result.add(piece.dropLast(1).trim() to lastCh.toString())
                            } else {
                                result.add(piece to "~")
                            }
                        }
                        buf.clear()
                    }
                    buf.append(w).append(' ')
                    val remAfter = remLen - (w.length + 1)
                    if (w.isNotEmpty() && w.last() in ",;:" && buf.length >= minComma && remAfter >= 24) {
                        val piece = buf.toString().trim()
                        val mark = piece.last().toString()
                        val body = piece.dropLast(1).trim()
                        if (body.isNotEmpty()) result.add(body to mark)
                        buf.clear()
                    }
                }
                val lastPiece = buf.toString().trim()
                if (lastPiece.isNotEmpty()) result.add(lastPiece to endPunct)
            }
        }
        return result
    }

    private fun enforceSibilants(src: String, repr1: String): String {
        if (src.isEmpty() || repr1.isEmpty()) return repr1
        fun fixPair(sw: String, rw: String): String {
            if (sw.any { it in 'A'..'Z' || it in 'a'..'z' }) return rw
            val expS = ArrayList<Char>(); val expZ = ArrayList<Char>()
            for (ch in sw) when (ch) {
                'س', 'ص', 'ث' -> expS.add('s')
                'ش' -> expS.add('S')
                'ز', 'ذ', 'ض', 'ظ' -> expZ.add('z')
                'ژ' -> expZ.add('Z')
            }
            val out = rw.toCharArray()
            val posS = ArrayList<Int>(); val posZ = ArrayList<Int>()
            for (i in out.indices) when (out[i]) {
                's', 'S' -> posS.add(i)
                'z', 'Z' -> posZ.add(i)
            }
            if (expS.size == posS.size) {
                for (i in posS.indices) out[posS[i]] = expS[i]
            } else if (expS.isNotEmpty() && expS.all { it == expS[0] }) {
                for (idx in posS) out[idx] = expS[0]
            }
            if (expZ.size == posZ.size) {
                for (i in posZ.indices) out[posZ[i]] = expZ[i]
            } else if (expZ.isNotEmpty() && expZ.all { it == expZ[0] }) {
                for (idx in posZ) out[idx] = expZ[0]
            }
            val expC = ArrayList<Char>()
            var hasZh = false
            for (ch in sw) when (ch) {
                'چ' -> expC.add('C')
                'ج' -> expC.add('j')
                'ژ' -> hasZh = true
            }
            if (expC.isNotEmpty()) {
                val posC = ArrayList<Int>()
                for (i in out.indices) when (out[i]) {
                    'C', 'j' -> posC.add(i)
                    'Z' -> if (!hasZh) posC.add(i)
                }
                if (expC.size == posC.size) {
                    for (i in posC.indices) out[posC[i]] = expC[i]
                } else if (expC.all { it == expC[0] }) {
                    for (idx in posC) out[idx] = expC[0]
                }
            }
            return String(out)
        }
        val sws = src.trim().split(_PRE_RE_7).filter { it.isNotEmpty() }
        val rws = repr1.trim().split(_PRE_RE_7).filter { it.isNotEmpty() }
        return if (sws.size == rws.size) {
            sws.indices.joinToString(" ") { fixPair(sws[it], rws[it]) }
        } else fixPair(src, repr1)
    }

    private fun runG2P(chunk: String, isStopped: () -> Boolean, allowZeroG2p: Boolean = true): String {
        val trimmed = chunk.trim()
        if (trimmed.isEmpty()) return ""
        if (allowZeroG2p) {
            PersianFastLexicon.lookupSingleWord(trimmed)?.let { return it }
            g2pCache.get(trimmed)?.let { return it }
        }
        if (isStopped()) return ""
        val res = PersianFastLexicon.phonemizeSpan(trimmed, allowZeroG2p) { sub ->
            runG2PChunked(sub, isStopped)
        }
        if (allowZeroG2p && res.isNotEmpty() && trimmed.length <= 180) {
            g2pCache.put(trimmed, res)
        }
        return res
    }

    private fun runG2PChunked(chunk: String, isStopped: () -> Boolean): String {
        val trimmed = chunk.trim()
        if (trimmed.isEmpty() || isStopped()) return ""
        g2pCache.get(trimmed)?.let { return it }
        if (trimmed.length <= 72) return runG2PWindow(trimmed, isStopped)

        val words = trimmed.split(_PRE_RE_7).filter { it.isNotEmpty() }
        val parts = ArrayList<String>()
        val buf = StringBuilder()
        for (w in words) {
            if (isStopped()) return ""
            if (buf.isNotEmpty() && buf.length + w.length + 1 > 68) {
                val r = runG2PWindow(buf.toString().trim(), isStopped)
                if (r.isNotEmpty()) parts.add(r)
                buf.clear()
            }
            if (buf.isNotEmpty()) buf.append(' ')
            buf.append(w)
        }
        if (buf.isNotEmpty() && !isStopped()) {
            val r = runG2PWindow(buf.toString().trim(), isStopped)
            if (r.isNotEmpty()) parts.add(r)
        }
        val joined = parts.joinToString(" ").trim()
        if (joined.isNotEmpty() && trimmed.length <= 180) g2pCache.put(trimmed, joined)
        return joined
    }

    private fun runG2PWindow(chunk: String, isStopped: () -> Boolean): String {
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
                    val decBuf = LongArray(maxSteps + 1)
                    decBuf[0] = 0L
                    var decLen = 1
                    var rowBuf = FloatArray(384)
                    for (step in 0 until maxSteps) {
                        if (isStopped()) return ""
                        val decArr = decBuf.copyOf(decLen)
                        OnnxTensor.createTensor(env, LongBuffer.wrap(decArr), longArrayOf(1L, decLen.toLong())).use { decIn ->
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
                                if (rowBuf.size < vocab) rowBuf = FloatArray(vocab)
                                val fb = logitsTensor.floatBuffer
                                fb.position((seqLen - 1) * vocab)
                                fb.get(rowBuf, 0, vocab)
                                var bestIdx = 0
                                var bestVal = Float.NEGATIVE_INFINITY
                                for (v in 0 until vocab) {
                                    val score = rowBuf[v]
                                    if (score > bestVal) {
                                        bestVal = score
                                        bestIdx = v
                                    }
                                }
                                if (bestIdx == 1) {
                                    val list = ArrayList<Long>(decLen)
                                    for (k in 0 until decLen) list.add(decBuf[k])
                                    val decoded = decodeBytes(list)
                                    if (decoded.isNotEmpty()) g2pCache.put(chunk, decoded)
                                    return decoded
                                }
                                decBuf[decLen++] = bestIdx.toLong()
                            }
                        }
                    }
                    // رسیدن به maxSteps بدون EOS: خروجی ممکن است بریده باشد، پس در g2pCache ذخیره نمی‌شود
                    val list = ArrayList<Long>(decLen)
                    for (k in 0 until decLen) list.add(decBuf[k])
                    return decodeBytes(list)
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

    private fun reprWordToLedaIpa(rw: String): String {
        if (rw.isEmpty()) return ""
        val bare = rw.removePrefix("?").replace("-", "")
        if (bare == "o") return r1Map["o"] ?: "o"

        var stem: String
        val suffixIpa: String
        when {
            rw.endsWith("-ye") -> { stem = rw.dropLast(3); suffixIpa = "-je" }
            rw.endsWith("-e") -> { stem = rw.dropLast(2); suffixIpa = "-e" }
            rw.endsWith("-yo") -> { stem = rw.dropLast(3); suffixIpa = "jo" }
            rw.endsWith("-vo") -> { stem = rw.dropLast(3); suffixIpa = "vo" }
            rw.endsWith("-o") -> { stem = rw.dropLast(2); suffixIpa = "o" }
            else -> { stem = rw; suffixIpa = "" }
        }
        stem = stem.replace("-", "")
        if (stem.isEmpty()) return ""

        val sb = StringBuilder()
        // در الگوی لدا، کلمات فارسی شروع‌شونده با مصوت همزه‌ی ابتدایی ʔ دارند
        if (stem[0] in VOWELS) {
            sb.append(r1Map["?"] ?: "ʔ")
        }
        for (ch in stem) {
            val m = r1Map[ch.toString()]
            if (m != null) sb.append(m)
        }
        sb.append(suffixIpa)
        return sb.toString()
    }

    private fun repr1ToLedaIpa(repr1: String): String {
        val out = ArrayList<String>()
        for (rw in repr1.split(_PRE_RE_7)) {
            val w = reprWordToLedaIpa(rw)
            if (w.isNotEmpty()) out.add(w)
        }
        return out.joinToString(" ")
    }

    private fun repr1ToManaIpa(repr1: String): String {
        val wordsIpa = ArrayList<String>()
        val oS = r1Map["o"] ?: "o"
        val iS = r1Map["i"] ?: "i"
        val yS = r1Map["y"] ?: "j"

        for (rw in repr1.split(_PRE_RE_7)) {
            if (rw.isEmpty()) continue
            val bare = rw.removePrefix("?").replace("-", "")
            if (bare == "o" && wordsIpa.isNotEmpty()) {
                val prev = wordsIpa.last()
                val endsI = prev.endsWith(iS) || prev.endsWith("i")
                val conn = if (endsI) yS + oS else oS
                wordsIpa[wordsIpa.lastIndex] = prev + conn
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
            if (stem.length >= 2 && stem[0] == '?' && stem[1] in VOWELS) {
                stem = stem.substring(1)
            }
            val units = ArrayList<Pair<String, Boolean>>()
            for (ch in stem) {
                val m = r1Map[ch.toString()]
                if (m != null) units.add(m to (ch in VOWELS))
            }
            val skip = (ez.isEmpty() && stem in unstressedParticles)
            if (!skip) {
                for (i in units.size - 1 downTo 0) {
                    if (units[i].second) {
                        val cond = stressBeforeOnset && i > 0 && !units[i - 1].second
                        val pos = if (cond) i - 1 else i
                        units.add(pos, "ˈ" to false)
                        break
                    }
                }
            }
            for (ch in ez) {
                val m = r1Map[ch.toString()]
                if (m != null) units.add(m to false)
            }
            val w = buildString { for (u in units) append(u.first) }
            if (w.isNotEmpty()) wordsIpa.add(w)
        }
        return wordsIpa.joinToString(" ")
    }

    private fun repr1ToIpa(repr1: String): String =
        if (activePhonemeStyle == "leda") repr1ToLedaIpa(repr1) else repr1ToManaIpa(repr1)

    private fun enIpaEndsWithVowel(enIpa: String): Boolean {
        for (i in enIpa.length - 1 downTo 0) {
            val ch = enIpa[i]
            if (ch == 'ː' || ch == 'ˈ' || ch == 'ˌ' || ch.isWhitespace()) continue
            return ch in IPA_VOWELS
        }
        return false
    }

    /**
     * تبدیل متن دوزبانه‌ی فارسی-انگلیسی به یک رشته‌ی IPA واحد برای لدا
     * با جایگذاری موقت واژه‌های انگلیسی جهت حفظ دقیق کسره‌ی اضافه توسط ByT5
     */
    private fun chunkToBilingualLedaIpa(chunk: String, isStopped: () -> Boolean): String {
        val ctx = appContext
        val hasFa = hasPersianLetters(chunk)
        val hasEn = hasLatinLetters(chunk)

        if (!hasFa && hasEn && ctx != null) {
            return EnglishEngine.toIpa(ctx, chunk)
        }
        if (!hasEn || ctx == null) {
            val repr1 = enforceSibilants(chunk, runG2P(chunk, isStopped))
            return if (repr1.isEmpty()) "" else repr1ToIpa(repr1)
        }

        val matches = EN_SPAN_RE.findAll(chunk).toList()
        if (matches.isEmpty()) {
            val repr1 = enforceSibilants(chunk, runG2P(chunk, isStopped))
            return if (repr1.isEmpty()) "" else repr1ToIpa(repr1)
        }

        val availablePool = PLACEHOLDER_POOL.filter { (faWord, _) -> faWord !in chunk }
        if (matches.size <= availablePool.size) {
            val masked = StringBuilder()
            var lastEnd = 0
            val replacements = ArrayList<Triple<String, String, String>>() // (faPlaceholder, expectedReprStem, enIpa)

            for ((idx, m) in matches.withIndex()) {
                masked.append(chunk.substring(lastEnd, m.range.first))
                val (faPh, reprPh) = availablePool[idx]
                val enIpa = EnglishEngine.toIpa(ctx, m.value)
                masked.append(' ').append(faPh).append(' ')
                replacements.add(Triple(faPh, reprPh.lowercase(), enIpa))
                lastEnd = m.range.last + 1
            }
            masked.append(chunk.substring(lastEnd))
            val maskedStr = masked.toString().replace(_PRE_RE_7, " ").trim()

            val repr1 = enforceSibilants(maskedStr, runG2P(maskedStr, isStopped, allowZeroG2p = false))
            if (repr1.isNotEmpty() && !isStopped()) {
                val maskedWords = maskedStr.split(_PRE_RE_7).filter { it.isNotEmpty() }
                val reprWords = repr1.split(_PRE_RE_7).filter { it.isNotEmpty() }
                val outTokens = ArrayList<String>(reprWords.size)
                var matchedCount = 0

                if (maskedWords.size == reprWords.size) {
                    val phByFa = replacements.associateBy { it.first }
                    for (i in reprWords.indices) {
                        val rw = reprWords[i]
                        val rep = phByFa[maskedWords[i]]
                        if (rep != null) {
                            outTokens.add(applyReprSuffixToEnIpa(rep.third, rw))
                            matchedCount++
                        } else {
                            val w = reprWordToLedaIpa(rw)
                            if (w.isNotEmpty()) outTokens.add(w)
                        }
                    }
                } else {
                    val phByStem = replacements.associateBy { it.second }
                    for (rw in reprWords) {
                        val baseStem = rw.substringBefore("-").removePrefix("?").lowercase()
                        val rep = phByStem[baseStem]
                        if (rep != null) {
                            outTokens.add(applyReprSuffixToEnIpa(rep.third, rw))
                            matchedCount++
                        } else {
                            val w = reprWordToLedaIpa(rw)
                            if (w.isNotEmpty()) outTokens.add(w)
                        }
                    }
                }

                if (matchedCount == replacements.size) {
                    return outTokens.joinToString(" ").trim()
                }
            }
        }

        // مسیر پشتیبان امن: تبدیل جداگانه‌ی هر بخش و اتصال رشته‌های IPA بدون افتادن هیچ کلمه‌ای
        val runs = ScriptRouter.splitRuns(chunk, defaultLang = "fa")
        val ipaParts = ArrayList<String>(runs.size)
        for (run in runs) {
            if (isStopped()) return ""
            val partIpa = if (run.lang == "en") {
                EnglishEngine.toIpa(ctx, run.text)
            } else {
                val r1 = enforceSibilants(run.text, runG2P(run.text, isStopped))
                if (r1.isEmpty()) "" else repr1ToIpa(r1)
            }
            if (partIpa.isNotEmpty()) ipaParts.add(partIpa)
        }
        return ipaParts.joinToString(" ").trim()
    }

    private fun applyReprSuffixToEnIpa(enIpa: String, reprWord: String): String {
        if (enIpa.isEmpty()) return ""
        val ez = when {
            reprWord.endsWith("-ye") || reprWord.endsWith("-e") ->
                if (enIpaEndsWithVowel(enIpa)) "-je" else "-e"
            reprWord.endsWith("-yo") || reprWord.endsWith("-o") ->
                if (enIpaEndsWithVowel(enIpa)) "jo" else "o"
            else -> ""
        }
        return enIpa + ez
    }

    private fun ipaToIds(ipaStr: String): LongArray {
        val pad = (idMap["_"] ?: 0).toLong()
        val ids = ArrayList<Long>(ipaStr.length * 2 + 4)
        ids.add((idMap["^"] ?: 1).toLong())
        ids.add(pad)
        for (ch in ipaStr) {
            val direct = idMap[ch.toString()]
            if (direct != null) {
                ids.add(direct.toLong())
                ids.add(pad)
            } else {
                val nfd = Normalizer.normalize(ch.toString(), Normalizer.Form.NFD)
                for (sub in nfd) {
                    val mapped = idMap[sub.toString()]
                    if (mapped != null) {
                        ids.add(mapped.toLong())
                        ids.add(pad)
                    }
                }
            }
        }
        ids.add((idMap["\$"] ?: 2).toLong())
        if (hasPadAfterEos) ids.add(pad)
        return ids.toLongArray()
    }

    private fun mapEndPunct(endPunct: String): String = when (endPunct) {
        "?!" -> "?"
        "…" -> ","
        "~" -> ","
        else -> endPunct
    }

    private fun singleSpanToIpa(span: String, isStopped: () -> Boolean): String {
        return if (activeBilingual && activePhonemeStyle == "leda") {
            chunkToBilingualLedaIpa(span, isStopped)
        } else {
            val repr1 = enforceSibilants(span, runG2P(span, isStopped))
            if (repr1.isEmpty()) "" else repr1ToIpa(repr1)
        }
    }

    private fun chunkToIpaPreservingPunct(chunk: String, isStopped: () -> Boolean): String {
        if (chunk.none { it == ',' || it == ';' || it == ':' }) {
            return singleSpanToIpa(chunk, isStopped)
        }
        val sb = StringBuilder()
        var start = 0
        for (i in chunk.indices) {
            val ch = chunk[i]
            if (ch == ',' || ch == ';' || ch == ':') {
                val seg = chunk.substring(start, i).trim()
                if (seg.isNotEmpty()) {
                    val ipa = singleSpanToIpa(seg, isStopped)
                    if (ipa.isNotEmpty()) {
                        if (sb.isNotEmpty() && sb.last() != ' ') sb.append(' ')
                        sb.append(ipa)
                    }
                }
                if (isStopped()) return ""
                if (sb.isNotEmpty() && sb.last() !in ",;:") {
                    sb.append(ch).append(' ')
                }
                start = i + 1
            }
        }
        if (start < chunk.length && !isStopped()) {
            val tail = chunk.substring(start).trim()
            if (tail.isNotEmpty()) {
                val ipa = singleSpanToIpa(tail, isStopped)
                if (ipa.isNotEmpty()) {
                    if (sb.isNotEmpty() && sb.last() != ' ') sb.append(' ')
                    sb.append(ipa)
                }
            }
        }
        return sb.toString().trim()
    }

    fun synthesizeChunk(
        chunk: String,
        endPunct: String,
        noiseScale: Float = 0.600f,
        lengthScale: Float = 1.0f,
        noiseW: Float = 0.70f,
        expressiveTone: Boolean = true,
        matchLoudness: Boolean = true,
        isStopped: () -> Boolean = { false }
    ): FloatArray = synthesizeChunkWithRate(
        chunk, endPunct, noiseScale, lengthScale, noiseW, expressiveTone, matchLoudness, isStopped
    ).first

    fun synthesizeChunkWithRate(
        chunk: String,
        endPunct: String,
        noiseScale: Float = 0.600f,
        lengthScale: Float = 1.0f,
        noiseW: Float = 0.70f,
        expressiveTone: Boolean = true,
        matchLoudness: Boolean = true,
        isStopped: () -> Boolean = { false }
    ): Pair<FloatArray, Int> {
        if (isStopped()) return FloatArray(0) to sampleRate
        return synchronized(lock) {
            if (isStopped()) return@synchronized FloatArray(0) to sampleRate
            val wav = synthesizeChunkInternal(chunk, endPunct, noiseScale, lengthScale, noiseW, expressiveTone, matchLoudness, isStopped)
            wav to sampleRate
        }
    }

    private fun synthesizeChunkInternal(
        chunk: String,
        endPunct: String,
        noiseScale: Float = 0.600f,
        lengthScale: Float = 1.0f,
        noiseW: Float = 0.70f,
        expressiveTone: Boolean = true,
        matchLoudness: Boolean = true,
        isStopped: () -> Boolean = { false }
    ): FloatArray {
        val cacheable = chunk.length <= 36
        val cacheKey = if (cacheable) {
            "$activeVoiceId|$chunk|$endPunct|$noiseScale|$lengthScale|$noiseW|$expressiveTone|$matchLoudness"
        } else ""
        if (cacheable) {
            shortAudioCache.get(cacheKey)?.let { return it }
        }

        if (isStopped()) return FloatArray(0)

        val ipaBody = chunkToIpaPreservingPunct(chunk, isStopped)
        if (ipaBody.isEmpty() || isStopped()) return FloatArray(0)

        val vp = mapEndPunct(endPunct)
        val fullIpa = if (vp.isNotEmpty() && !ipaBody.endsWith(vp)) "$ipaBody$vp" else ipaBody
        val ids = ipaToIds(fullIpa)
        if (ids.size <= 3) return FloatArray(0)

        var rawWav: FloatArray
        if (activeNativeProsody) {
            // صدای لدا: پیش‌فرض 0.667 و هماهنگی خودکار noise_w (0.80 در حالت پیش‌فرض) با اسلایدر کاربر
            val ns = noiseScale.coerceIn(0.20f, 0.85f)
            val ls = (lengthScale * activeDefaultLengthScale).coerceIn(0.45f, 2.0f)
            val nw = (activeDefaultNoiseW + (ns - activeDefaultNoiseScale) * 0.50f).coerceIn(0.55f, 0.88f)
            rawWav = runVits(ids, ns, ls, nw)
        } else {
            var ns = noiseScale.coerceIn(0.20f, 0.80f)
            var ls = (lengthScale * activeDefaultLengthScale).coerceIn(0.45f, 2.0f)
            var nw = noiseW.coerceIn(0.20f, 0.90f)
            if (expressiveTone) {
                when (endPunct) {
                    "?" -> { ns = (ns + 0.08f).coerceAtMost(0.75f); nw = (nw + 0.10f).coerceAtMost(0.88f); ls = (ls * 0.98f).coerceAtLeast(0.55f) }
                    "!" -> { ns = (ns + 0.10f).coerceAtMost(0.75f); nw = (nw + 0.12f).coerceAtMost(0.88f); ls = (ls * 0.94f).coerceAtLeast(0.55f) }
                    "?!" -> { ns = (ns + 0.12f).coerceAtMost(0.75f); nw = (nw + 0.14f).coerceAtMost(0.88f); ls = (ls * 0.95f).coerceAtLeast(0.55f) }
                    "…" -> { ls = (ls * 1.08f).coerceAtMost(1.80f) }
                }
            }
            rawWav = runVits(ids, ns, ls, nw)
            if (expressiveTone) rawWav = applyExpressiveContour(rawWav, endPunct)
        }

        var finalWav = trimSafe(rawWav, endPunct.isEmpty() || endPunct == "~")
        if (matchLoudness && finalWav.isNotEmpty()) {
            finalWav = AudioUtils.matchActiveRms(finalWav, sampleRate, targetRms = 0.16f, maxPeak = 0.94f)
        }
        if (cacheable && finalWav.isNotEmpty()) {
            shortAudioCache.put(cacheKey, finalWav)
        }
        return finalWav
    }

    private fun runVits(ids: LongArray, ns: Float, ls: Float, nw: Float): FloatArray {
        val lenArr = longArrayOf(ids.size.toLong())
        val scalesArr = floatArrayOf(ns, ls, nw)
        return OnnxTensor.createTensor(env, LongBuffer.wrap(ids), longArrayOf(1L, ids.size.toLong())).use { tIn ->
            OnnxTensor.createTensor(env, LongBuffer.wrap(lenArr), longArrayOf(1L)).use { tLen ->
                OnnxTensor.createTensor(env, FloatBuffer.wrap(scalesArr), longArrayOf(3L)).use { tScales ->
                    val feeds = HashMap<String, OnnxTensor>(4)
                    feeds["input"] = tIn
                    feeds["input_lengths"] = tLen
                    feeds["scales"] = tScales
                    var tSid: OnnxTensor? = null
                    try {
                        if (hasSid) {
                            tSid = OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(0L)), longArrayOf(1L))
                            feeds["sid"] = tSid
                        }
                        val shouldShrink = ids.size >= 450 || ((++vitsRunCount) % 48 == 0)
                        if (shouldShrink) {
                            OrtSession.RunOptions().use { runOpts ->
                                try { runConfigMethod?.invoke(runOpts, "memory.enable_memory_arena_shrinkage", "cpu:0") } catch (_: Exception) {}
                                ttsSession.run(feeds, runOpts).use { res ->
                                    val fb = (res.get(0) as OnnxTensor).floatBuffer
                                    FloatArray(fb.remaining()).also { fb.get(it) }
                                }
                            }
                        } else {
                            ttsSession.run(feeds).use { res ->
                                val fb = (res.get(0) as OnnxTensor).floatBuffer
                                FloatArray(fb.remaining()).also { fb.get(it) }
                            }
                        }
                    } finally {
                        tSid?.close()
                    }
                }
            }
        }
    }

    private fun computeFrameRms(wav: FloatArray): Pair<FloatArray, Int> {
        val hop = (sampleRate * 0.010f).toInt().coerceAtLeast(1)
        val win = (sampleRate * 0.020f).toInt().coerceAtLeast(1)
        if (wav.size < win) return floatArrayOf(0f) to hop
        val n = (wav.size - win) / hop + 1
        val rms = FloatArray(n)
        for (i in 0 until n) {
            val start = i * hop
            var sum = 0.0
            for (j in 0 until win) {
                val v = wav[start + j].toDouble()
                sum += v * v
            }
            rms[i] = sqrt(sum / win).toFloat()
        }
        return rms to hop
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

        var out = FloatArray((samples.size * 1.15f).toInt().coerceAtLeast(1024))
        var outLen = 0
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
            if (outLen == out.size) {
                out = out.copyOf(out.size + (out.size ushr 1).coerceAtLeast(1024))
            }
            out[outLen++] = v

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

        return if (outLen == out.size) out else out.copyOf(outLen)
    }

    private fun trimSafe(samples: FloatArray, isContinuation: Boolean): FloatArray {
        if (samples.size < 800) return samples
        val (rms, hop) = computeFrameRms(samples)
        var firstAct = -1
        var lastAct = -1
        for (i in rms.indices) {
            if (rms[i] > 0.005f) {
                if (firstAct == -1) firstAct = i
                lastAct = i
            }
        }
        if (firstAct == -1 || lastAct - firstAct < 2) return samples

        val leadMs = if (isContinuation) 0.015f else 0.030f
        val tailMs = if (isContinuation) 0.015f else 0.040f
        val sIdx = (firstAct * hop - (sampleRate * leadMs).toInt()).coerceAtLeast(0)
        val eIdx = ((lastAct + 1) * hop + (sampleRate * tailMs).toInt()).coerceAtMost(samples.lastIndex)
        if (eIdx - sIdx < 400) return samples

        val out = samples.copyOfRange(sIdx, eIdx + 1)
        val fade = minOf((sampleRate * 0.005f).toInt(), out.size / 4)
        for (i in 0 until fade) {
            val g = i.toFloat() / fade
            out[i] *= g
            out[out.lastIndex - i] *= g
        }
        return out
    }

    fun pauseForPunct(punct: String): Float = when (punct) {
        "", "~" -> 0.0f
        "," -> 0.045f
        ";", ":" -> 0.075f
        "…" -> 0.170f
        "?", "!", "?!" -> 0.125f
        "." -> 0.095f
        else -> 0.0f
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
