package com.ganji.tts

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.LruCache
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.text.Normalizer
import java.util.Locale
import java.util.zip.GZIPInputStream

object EnglishEngine {
    private val _PRE_RE_1 = Regex("""(?<=[.!?])\s+""")
    private val _PRE_RE_2 = Regex("""\s+([.,!?;:])""")
    private val _PRE_RE_3 = Regex("""(?<![A-Za-z])(?:[A-Za-z]\.){2,}[A-Za-z]?(?![A-Za-z])""")
    private val _PRE_RE_4 = Regex("""(?<=[A-Za-z])(?=\d)|(?<=\d)(?=[A-Za-z])""")
    private val _PRE_RE_5 = Regex("""\b(\d+)\.(\d+)\b""")
    private val _PRE_RE_6 = Regex("""\b(\d+)\b""")
    const val DEFAULT_SR = 22050
    private const val ASSET_DIR = "ravyar_en"
    private const val STAMP = ".en_v300_ok"
    private val lock = Any()
    private val lexLock = Any()

    @Volatile private var activeVoiceId: String = ""
    @Volatile private var sampleRate: Int = DEFAULT_SR
    private var env: OrtEnvironment? = null
    @Volatile private var session: OrtSession? = null
    private var phonemeIdMap: HashMap<String, IntArray> = HashMap()
    private var bosId = 1; private var eosId = 2; private var padId = 0
    private var hasSid = false
    @Volatile private var lexicon: CompactLexicon? = null

    fun currentSampleRate(): Int = sampleRate

    private class CompactLexicon(private val file: File) : AutoCloseable {
        private val blockKeys = ArrayList<String>(2400)
        private val blockOffsets = ArrayList<Long>(2400)
        private val fileLen: Long = file.length()
        private val raf = RandomAccessFile(file, "r")
        private val rafLock = Any()
        private val cache = LruCache<String, String>(1024)

        init {
            val blockStride = 64
            BufferedInputStream(FileInputStream(file), 65536).use { bis ->
                val lineBuf = ByteArray(512)
                var linePos = 0
                var offset = 0L
                var lineStart = 0L
                var lineNo = 0
                while (true) {
                    val b = bis.read()
                    if (b < 0) {
                        if (linePos > 0 && lineNo % blockStride == 0) recordBlock(lineBuf, linePos, lineStart)
                        break
                    }
                    offset++
                    if (b == '\n'.code) {
                        if (lineNo % blockStride == 0 && linePos > 0) recordBlock(lineBuf, linePos, lineStart)
                        lineNo++
                        linePos = 0
                        lineStart = offset
                    } else if (linePos < lineBuf.size) {
                        lineBuf[linePos++] = b.toByte()
                    }
                }
            }
        }

        private fun recordBlock(buf: ByteArray, len: Int, startOffset: Long) {
            var tab = -1
            for (i in 0 until len) if (buf[i] == '\t'.code.toByte()) { tab = i; break }
            if (tab > 0) {
                blockKeys.add(String(buf, 0, tab, Charsets.UTF_8))
                blockOffsets.add(startOffset)
            }
        }

        fun lookup(wordLower: String): String? {
            if (blockKeys.isEmpty()) return null
            cache.get(wordLower)?.let { return if (it.isEmpty()) null else it }

            var lo = 0
            var hi = blockKeys.size - 1
            var blockIdx = -1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val cmp = blockKeys[mid].compareTo(wordLower)
                if (cmp <= 0) {
                    blockIdx = mid
                    lo = mid + 1
                } else {
                    hi = mid - 1
                }
            }
            if (blockIdx < 0) {
                cache.put(wordLower, "")
                return null
            }

            val startOff = blockOffsets[blockIdx]
            val endOff = if (blockIdx + 1 < blockOffsets.size) blockOffsets[blockIdx + 1] else fileLen
            val byteLen = (endOff - startOff).toInt().coerceIn(0, 65536)
            if (byteLen == 0) return null

            val chunk = ByteArray(byteLen)
            synchronized(rafLock) {
                raf.seek(startOff)
                raf.readFully(chunk)
            }
            val text = String(chunk, Charsets.UTF_8)
            var pos = 0
            while (pos < text.length) {
                var nl = text.indexOf('\n', pos)
                if (nl < 0) nl = text.length
                val tab = text.indexOf('\t', pos)
                if (tab in (pos + 1) until nl) {
                    val k = text.substring(pos, tab)
                    val cmp = k.compareTo(wordLower)
                    if (cmp == 0) {
                        val v = text.substring(tab + 1, nl).trimEnd('\r')
                        cache.put(wordLower, v)
                        return v
                    }
                    if (cmp > 0) break
                }
                pos = nl + 1
            }
            cache.put(wordLower, "")
            return null
        }

        override fun close() {
            try { raf.close() } catch (_: Throwable) {}
        }
    }

    private fun ensureDefaultFiles(ctx: Context): File {
        val dir = File(ctx.applicationContext.filesDir, ASSET_DIR)
        val stamp = File(dir, STAMP)
        if (!stamp.isFile) {
            dir.mkdirs()
            // پاک‌سازی مدل قدیمی Lessac برای آزادسازی فضای گوشی کاربران آپدیت‌شده
            File(dir, "piper_voice.onnx").delete()
            File(dir, "ravyar_piper_profile.json").delete()

            val list = ctx.assets.list(ASSET_DIR) ?: emptyArray()
            for (name in list) {
                if (name.endsWith(".gz") && name.startsWith("en_ipa_lexicon")) {
                    val out = File(dir, "en_ipa_lexicon.tsv")
                    ctx.assets.open("$ASSET_DIR/$name").use { inp ->
                        GZIPInputStream(inp).use { gz -> FileOutputStream(out).use { gz.copyTo(it, 65536) } }
                    }
                } else {
                    val out = File(dir, name)
                    ctx.assets.open("$ASSET_DIR/$name").use { inp ->
                        FileOutputStream(out).use { inp.copyTo(it, 65536) }
                    }
                }
            }
            stamp.writeText("ok")
        }
        return dir
    }

    /** بارگذاری صرفاً واژه‌نامه‌ی سبک انگلیسی (کمتر از 200 کیلوبایت رم) بدون نیاز به مدل ONNX دوم */
    @Volatile private var techLexicon: Map<String, String> = emptyMap()

    fun ensureLexicon(ctx: Context) {
        if (lexicon != null) return
        synchronized(lexLock) {
            if (lexicon != null) return
            if (techLexicon.isEmpty()) {
                try {
                    val tm = HashMap<String, String>(600)
                    ctx.applicationContext.assets.open("en_tech_lexicon.tsv").bufferedReader(Charsets.UTF_8).useLines { lines ->
                        lines.forEach { ln ->
                            val tab = ln.indexOf('\t')
                            if (tab > 0 && tab + 1 < ln.length) {
                                tm[ln.substring(0, tab)] = ln.substring(tab + 1)
                            }
                        }
                    }
                    techLexicon = tm
                } catch (_: Exception) {}
            }
            val defDir = ensureDefaultFiles(ctx)
            val lexFile = File(defDir, "en_ipa_lexicon.tsv")
            if (lexFile.isFile) {
                lexicon = CompactLexicon(lexFile)
            }
        }
    }

    /** تبدیل متن انگلیسی به IPA تمیز برای استفاده در صدای دوزبانه‌ی لدا و موتور انگلیسی */
    fun toIpa(ctx: Context, rawText: String): String {
        ensureLexicon(ctx)
        val clean = normalizeNumbers(rawText)
        return textToIpa(clean)
            .replace("\u200d", "")
            .replace("\u0361", "")
            .replace("\u035c", "")
            .trim()
    }

    fun hasActiveModel(ctx: Context): Boolean = VoiceManager.hasCustomEnglishVoiceActive(ctx)

    fun ensureInitialized(ctx: Context) {
        ensureLexicon(ctx)
        val wantId = VoiceManager.getActiveEnglishVoiceId(ctx)
        if (wantId == VoiceManager.BUILTIN_EN_ID) {
            if (session != null) {
                synchronized(lock) { unloadSessionLocked() }
            }
            activeVoiceId = wantId
            return
        }
        if (session != null && activeVoiceId == wantId) return
        synchronized(lock) {
            val curWant = VoiceManager.getActiveEnglishVoiceId(ctx)
            if (curWant == VoiceManager.BUILTIN_EN_ID) {
                unloadSessionLocked()
                activeVoiceId = curWant
                return
            }
            if (session != null && activeVoiceId == curWant) return
            val defDir = ensureDefaultFiles(ctx)
            if (env == null) env = OrtEnvironment.getEnvironment()
            loadVoiceLocked(ctx, defDir, curWant)
        }
    }

    fun switchVoice(ctx: Context, voiceId: String) {
        ensureLexicon(ctx)
        synchronized(lock) {
            VoiceManager.setActiveEnglishVoice(ctx, voiceId)
            if (voiceId == VoiceManager.BUILTIN_EN_ID) {
                unloadSessionLocked()
                activeVoiceId = voiceId
                return
            }
            val defDir = ensureDefaultFiles(ctx)
            if (env == null) env = OrtEnvironment.getEnvironment()
            loadVoiceLocked(ctx, defDir, voiceId)
        }
    }

    fun preloadAsync(ctx: Context) {
        val appCtx = ctx.applicationContext
        Thread({
            try {
                ensureLexicon(appCtx)
                if (VoiceManager.hasCustomEnglishVoiceActive(appCtx)) {
                    ensureInitialized(appCtx)
                }
            } catch (_: Exception) {}
        }, "RavyarEnPreload").start()
    }

    private fun unloadSessionLocked() {
        try { session?.close() } catch (_: Exception) {}
        session = null
    }

    private fun loadVoiceLocked(ctx: Context, defDir: File, voiceId: String) {
        val customModel = VoiceManager.getEnglishModelFile(ctx, voiceId)
        if (!customModel.isFile) {
            unloadSessionLocked()
            activeVoiceId = VoiceManager.BUILTIN_EN_ID
            return
        }
        val customCfg = VoiceManager.getEnglishConfigFile(ctx, voiceId)
        val cfgFile = if (customCfg.isFile) customCfg else File(defDir, "piper_voice.onnx.json")

        val cfg = JSONObject(cfgFile.readText(Charsets.UTF_8))
        val newSr = cfg.optJSONObject("audio")?.optInt("sample_rate", DEFAULT_SR)
            ?: cfg.optInt("sample_rate", DEFAULT_SR)
        val pidJson = cfg.getJSONObject("phoneme_id_map")
        val map = HashMap<String, IntArray>(pidJson.length() * 2)
        val keys = pidJson.keys()
        while (keys.hasNext()) {
            val k = keys.next(); val v = pidJson.get(k)
            if (v is JSONArray) map[k] = IntArray(v.length()) { v.getInt(it) }
            else if (v is Number) map[k] = intArrayOf(v.toInt())
        }
        val newBos = map["^"]?.firstOrNull() ?: 1
        val newEos = map["\$"]?.firstOrNull() ?: 2
        val newPad = map["_"]?.firstOrNull() ?: 0

        val opts = OrtSession.SessionOptions().apply {
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
            setIntraOpNumThreads(2)
            setInterOpNumThreads(1)
            setMemoryPatternOptimization(false)
            try {
                addConfigEntry("session.intra_op.allow_spinning", "1")
                addConfigEntry("session.inter_op.allow_spinning", "0")
                addConfigEntry("session.set_denormal_as_zero", "1")
                addConfigEntry("session.enable_mem_reuse", "1")
            } catch (_: Exception) {}
        }
        val newSess = try {
            env!!.createSession(customModel.absolutePath, opts)
        } finally {
            try { opts.close() } catch (_: Exception) {}
        }
        val newHasSid = newSess.inputNames.contains("sid")
        unloadSessionLocked()
        sampleRate = newSr
        phonemeIdMap = map
        bosId = newBos
        eosId = newEos
        padId = newPad
        hasSid = newHasSid
        session = newSess
        activeVoiceId = voiceId
    }

    fun synthesize(ctx: Context, rawText: String, isStopped: () -> Boolean, onChunk: (FloatArray, Int) -> Boolean) {
        ensureInitialized(ctx)
        if (session == null) return
        val matchLoudness = RavyarPrefs.isLoudnessMatch(ctx)
        val clean = normalizeNumbers(rawText)
        val clauses = clean.split(_PRE_RE_1).map { it.trim() }.filter { it.isNotEmpty() }
        for ((idx, clause) in clauses.withIndex()) {
            if (isStopped()) break
            val ipa = textToIpa(clause)
            if (ipa.isEmpty()) continue
            var wav = synchronized(lock) { synthesizeIpaLocked(ipa) }
            val sr = sampleRate
            if (matchLoudness && wav.isNotEmpty()) {
                wav = AudioUtils.matchActiveRms(wav, sr, targetRms = 0.16f, maxPeak = 0.94f)
            }
            if (wav.isNotEmpty() && !onChunk(wav, sr)) break
            if (!isStopped() && idx < clauses.size - 1) {
                if (!onChunk(FloatArray(sr * 100 / 1000), sr)) break
            }
        }
    }

    private fun synthesizeIpaLocked(ipa: String): FloatArray {
        val e = env ?: return FloatArray(0)
        val s = session ?: return FloatArray(0)
        val nfd = Normalizer.normalize(ipa, Normalizer.Form.NFD)
        val idList = ArrayList<Long>(nfd.length * 2 + 4)
        idList.add(bosId.toLong()); idList.add(padId.toLong())
        for (ch in nfd) {
            val mapped = phonemeIdMap[ch.toString()] ?: continue
            for (id in mapped) idList.add(id.toLong())
            idList.add(padId.toLong())
        }
        idList.add(eosId.toLong())
        if (idList.size <= 3) return FloatArray(0)
        val ids = LongArray(idList.size) { idList[it] }
        val lenArr = longArrayOf(ids.size.toLong())
        val scales = floatArrayOf(0.667f, 0.92f, 0.80f)
        var rawAudio = FloatArray(0)
        OnnxTensor.createTensor(e, LongBuffer.wrap(ids), longArrayOf(1L, ids.size.toLong())).use { inpT ->
            OnnxTensor.createTensor(e, LongBuffer.wrap(lenArr), longArrayOf(1L)).use { lenT ->
                OnnxTensor.createTensor(e, FloatBuffer.wrap(scales), longArrayOf(3L)).use { scT ->
                    val feeds = HashMap<String, OnnxTensor>(4)
                    feeds["input"] = inpT; feeds["input_lengths"] = lenT; feeds["scales"] = scT
                    var sidT: OnnxTensor? = null
                    try {
                        if (hasSid) {
                            sidT = OnnxTensor.createTensor(e, LongBuffer.wrap(longArrayOf(0L)), longArrayOf(1L))
                            feeds["sid"] = sidT
                        }
                        s.run(feeds).use { res ->
                            val fb = (res[0] as OnnxTensor).floatBuffer
                            rawAudio = FloatArray(fb.remaining())
                            fb.get(rawAudio)
                        }
                    } finally { sidT?.close() }
                }
            }
        }
        val trimmed = AudioUtils.trimGentle(rawAudio, sampleRate)
        if (trimmed.isNotEmpty()) AudioUtils.normalizePeak(trimmed, 0.90f)
        return trimmed
    }

    private fun spellWord(word: String): String =
        word.mapNotNull { EN_LETTER_IPA[it.lowercaseChar()] }.joinToString(" ")

    private fun hasEnVowel(s: String): Boolean =
        s.any { it.lowercaseChar() in "aeiouy" }

    private fun shouldSpellAbbrev(tok: String, low: String): Boolean {
        if (low in EN_ALWAYS_SPELL) return true
        val allCaps = tok.length >= 2 && tok.all { it in 'A'..'Z' }
        if (allCaps) {
            if (low in EN_UPPER_ONLY_SPELL) return true
            if (tok.length in 2..5 && !hasEnVowel(tok)) return true
            if (tok.length in 2..3 && low !in EN_UPPER_WORDS) return true
        }
        return false
    }

    private fun textToIpa(text: String): String {
        val lex = lexicon
        val tokens = EN_TOKEN_RE.findAll(text).map { it.value }.toList()
        val out = mutableListOf<String>()
        for (idx in tokens.indices) {
            val tok = tokens[idx]
            if (tok.length == 1 && tok[0] in ".,!?;:") { out.add(tok); continue }
            val low = tok.lowercase(Locale.ROOT)
            val special = EN_SPECIAL_IPA[low] ?: techLexicon[low]
            if (special != null) { out.add(special); continue }

            // تک‌حرف بزرگ (مثل A در A57 یا G در 5G یا K در 4K)
            if (tok.length == 1 && tok[0] in 'A'..'Z' && tok != "I") {
                val nextLow = tokens.getOrNull(idx + 1)?.lowercase(Locale.ROOT) ?: ""
                if (tok != "A" || idx == tokens.lastIndex || nextLow in EN_NUM_WORD_SET) {
                    val singleIpa = EN_LETTER_IPA[tok[0].lowercaseChar()]
                    if (singleIpa != null) { out.add(singleIpa); continue }
                }
            }

            // مخفف‌ها (حتی قبل از دیکشنری حروف کوچک، تا US/IT/ID/APK/TTS اشتباه خوانده نشوند)
            if (shouldSpellAbbrev(tok, low)) {
                val sp = spellWord(tok)
                if (sp.isNotEmpty()) { out.add(sp); continue }
            }

            // مخفف‌های جمع یا ملکی (مثل APKs، PDFs، URLs، API's)
            val abbrBase = when {
                tok.endsWith("'s") && tok.length >= 4 -> tok.dropLast(2)
                tok.endsWith("s") && tok.length >= 3 && tok.dropLast(1).all { it in 'A'..'Z' } -> tok.dropLast(1)
                else -> null
            }
            if (abbrBase != null && shouldSpellAbbrev(abbrBase, abbrBase.lowercase(Locale.ROOT))) {
                val sp = spellWord(abbrBase)
                if (sp.isNotEmpty()) { out.add(sp + "z"); continue }
            }

            val direct = lex?.lookup(low)
            when {
                direct != null -> out.add(direct)
                low.endsWith("'s") && lex?.lookup(low.dropLast(2)) != null -> out.add(lex.lookup(low.dropLast(2))!! + "z")
                low.endsWith("s") && low.length > 2 && lex?.lookup(low.dropLast(1)) != null -> out.add(lex.lookup(low.dropLast(1))!! + "z")
                low.endsWith("ed") && low.length > 3 && lex?.lookup(low.dropLast(2)) != null -> out.add(lex.lookup(low.dropLast(2))!! + "d")
                low.endsWith("ing") && low.length > 4 && lex?.lookup(low.dropLast(3)) != null -> out.add(lex.lookup(low.dropLast(3))!! + "ɪŋ")
                low.length in 2..5 && low.all { it in 'a'..'z' } && !hasEnVowel(low) -> {
                    val sp = spellWord(low)
                    if (sp.isNotEmpty()) out.add(sp)
                }
                else -> fallbackWordToIpa(low).takeIf { it.isNotEmpty() }?.let { out.add(it) }
            }
        }
        return out.joinToString(" ").replace(_PRE_RE_2, "$1").trim()
    }

    private fun fallbackWordToIpa(word: String): String {
        val sb = StringBuilder(); var i = 0
        while (i < word.length) {
            val two = if (i + 1 < word.length) word.substring(i, i + 2) else ""
            when (two) {
                "sh" -> { sb.append("ʃ"); i += 2; continue }
                "ch" -> { sb.append("tʃ"); i += 2; continue }
                "th" -> { sb.append("θ"); i += 2; continue }
                "ph" -> { sb.append("f"); i += 2; continue }
                "oo" -> { sb.append("uː"); i += 2; continue }
                "ee" -> { sb.append("iː"); i += 2; continue }
                "ng" -> { sb.append("ŋ"); i += 2; continue }
            }
            val ch = word[i]
            sb.append(when (ch) {
                'a' -> "æ"
                'c' -> if (i + 1 < word.length && word[i + 1] in "eiy") "s" else "k"
                'e' -> if (i == word.length - 1 && word.length > 2) "" else "ɛ"
                'g' -> "ɡ"; 'i' -> "ɪ"; 'j' -> "dʒ"; 'o' -> "ɑ"; 'q' -> "k"
                'r' -> "ɹ"; 'u' -> "ʌ"; 'x' -> "ks"
                'y' -> if (i == 0) "j" else "i"
                else -> ch.toString()
            })
            i++
        }
        return sb.toString()
    }

    private fun normalizeNumbers(raw: String): String {
        var t = raw.replace("%", " percent ").replace("@", " at ").replace("_", " ").replace("/", " ")
        // تبدیل مخفف‌های نقطه‌دار مثل U.S.A. یا P.M. به USA و PM
        t = _PRE_RE_3.replace(t) { m ->
            m.value.replace(".", "")
        }
        // جداسازی حرف و عدد (مثل A57 -> A 57، 5G -> 5 G، MP3 -> MP 3، 4K -> 4 K)
        t = _PRE_RE_4.replace(t, " ")
        t = _PRE_RE_5.replace(t) { m ->
            val a = m.groupValues[1].toIntOrNull()
            val bDigits = m.groupValues[2].map { enSmall(it - '0') }.joinToString(" ")
            if (a != null && a < 10000) "${enIntToWords(a)} point $bDigits" else m.value
        }
        t = _PRE_RE_6.replace(t) { m ->
            val n = m.groupValues[1].toIntOrNull()
            if (n != null && n in 0..9999) enIntToWords(n)
            else m.groupValues[1].map { enSmall(it - '0') }.joinToString(" ")
        }
        return t
    }

    private fun enSmall(n: Int): String = when (n) {
        0 -> "zero"; 1 -> "one"; 2 -> "two"; 3 -> "three"; 4 -> "four"
        5 -> "five"; 6 -> "six"; 7 -> "seven"; 8 -> "eight"; 9 -> "nine"
        10 -> "ten"; 11 -> "eleven"; 12 -> "twelve"; 13 -> "thirteen"; 14 -> "fourteen"
        15 -> "fifteen"; 16 -> "sixteen"; 17 -> "seventeen"; 18 -> "eighteen"; 19 -> "nineteen"
        else -> ""
    }

    private fun enIntToWords(n: Int): String {
        if (n < 20) return enSmall(n)
        val tens = arrayOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
        if (n < 100) {
            val t = n / 10; val o = n % 10
            return if (o == 0) tens[t] else "${tens[t]} ${enSmall(o)}"
        }
        if (n < 1000) {
            val h = n / 100; val rem = n % 100
            return if (rem == 0) "${enSmall(h)} hundred" else "${enSmall(h)} hundred ${enIntToWords(rem)}"
        }
        val th = n / 1000; val rem = n % 1000
        return if (rem == 0) "${enIntToWords(th)} thousand" else "${enIntToWords(th)} thousand ${enIntToWords(rem)}"
    }


    private val EN_SPECIAL_IPA = mapOf(
        "wifi" to "wˈaɪfaɪ", "wi-fi" to "wˈaɪfaɪ", "onnx" to "ˈɑːnɪks",
        "ios" to "ˈaɪ ˈoʊ ˈɛs", "macos" to "mˈæk ˈoʊ ˈɛs", "json" to "dʒˈeɪsən",
        "jpeg" to "dʒˈeɪpɛɡ", "oled" to "ˈoʊlɛd", "amoled" to "ˈæmoʊlɛd",
        "vits" to "vˈɪts", "hz" to "hˈɜːɹts", "khz" to "kˈɪləhɜːɹts",
        "mhz" to "mˈɛɡəhɜːɹts", "ghz" to "ɡˈɪɡəhɜːɹts",
        "etc" to "ɛtsˈɛtəɹə", "vs" to "vˈɜːɹsəs", "dr" to "dˈɑːktəɹ", "mr" to "mˈɪstəɹ"
    )
    private val EN_ALWAYS_SPELL = setOf(
        "apk", "tts", "stt", "asr", "ocr", "vpn", "pdf", "sms", "mms", "usb",
        "cpu", "gpu", "npu", "tpu", "url", "uri", "api", "sdk", "ndk", "jdk",
        "jvm", "gui", "cli", "ssh", "ftp", "dns", "tcp", "udp", "ssl", "tls",
        "http", "https", "html", "css", "xml", "sql", "php", "svg", "png", "jpg",
        "mkv", "pcm", "dsp", "ipa", "llm", "gpt", "nlp", "fhd", "uhd", "qhd",
        "fps", "dpi", "ppi", "ssd", "hdd", "nvme", "hdmi", "vga", "nfc", "lte",
        "gps", "otp", "atm", "lcd", "vip", "ceo", "cto", "cfo", "faq", "aes",
        "gcm", "sha", "rsa", "rgb", "hdr", "sdr", "usa", "uae", "bbc", "cnn",
        "fbi", "cia", "bmw", "amd", "ibm", "rtl", "ltr", "adb", "oot", "wtf"
    )
    private val EN_UPPER_ONLY_SPELL = setOf(
        "us", "uk", "un", "eu", "it", "id", "ai", "ml", "dl", "ui", "ux",
        "os", "pc", "tv", "hd", "sd", "ip", "qr", "ok", "kb", "mb", "gb", "tb",
        "am", "pm", "ms", "ns", "pr", "hr", "qa", "db", "io", "vm", "vr", "ar",
        "xr", "ir", "uv", "ac", "dc", "fm", "hp", "lg", "led", "aux", "mp"
    )
    private val EN_UPPER_WORDS = setOf(
        "and", "the", "for", "not", "you", "are", "all", "one", "two", "six",
        "ten", "new", "old", "big", "top", "low", "pro", "max", "off", "out",
        "yes", "now", "day", "way", "app", "ram", "sim", "pin", "zip", "rar",
        "tar", "wav", "bin", "hex", "bot", "log", "doc", "mod", "mac", "lan",
        "wan", "win", "run", "get", "set", "add", "end", "pay", "buy", "use",
        "see", "try", "can", "may", "how", "why", "who", "her", "his", "our",
        "its", "has", "had", "was", "but", "too", "via", "per", "key", "map",
        "net", "web", "box", "bit", "bug", "fix", "tag", "tab", "bar", "sum",
        "min", "sub", "int", "str", "var", "val", "fun", "let", "err", "rom"
    )
    private val EN_NUM_WORD_SET = setOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
        "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen",
        "seventeen", "eighteen", "nineteen", "twenty", "thirty", "forty", "fifty",
        "sixty", "seventy", "eighty", "ninety", "hundred", "thousand"
    )

    private val EN_TOKEN_RE = Regex("""[A-Za-z']+|[.,!?;:]""")
    private val EN_LETTER_IPA = mapOf(
        'a' to "ˈeɪ", 'b' to "bˈiː", 'c' to "sˈiː", 'd' to "dˈiː", 'e' to "ˈiː",
        'f' to "ˈɛf", 'g' to "dʒˈiː", 'h' to "ˈeɪtʃ", 'i' to "ˈaɪ", 'j' to "dʒˈeɪ",
        'k' to "kˈeɪ", 'l' to "ˈɛl", 'm' to "ˈɛm", 'n' to "ˈɛn", 'o' to "ˈoʊ",
        'p' to "pˈiː", 'q' to "kjˈuː", 'r' to "ˈɑːɹ", 's' to "ˈɛs", 't' to "tˈiː",
        'u' to "jˈuː", 'v' to "vˈiː", 'w' to "dˈʌbəljuː", 'x' to "ˈɛks", 'y' to "wˈaɪ", 'z' to "zˈiː"
    )
}
