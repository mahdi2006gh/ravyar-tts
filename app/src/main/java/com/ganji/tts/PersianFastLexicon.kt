package com.ganji.tts

import android.content.Context
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * واژه‌نامه‌ی بزرگ و سریع فارسی (15k+ واژه + واژه‌های منتخب UI/صفحه‌کلید)
 * همراه با حل‌کننده‌ی کامل اعراب فارسی (َ ِ ُ ّ ْ) و مسیر سه‌لایه‌ی Zero-G2P
 * برای کاهش شدید فراخوانی ByT5 G2P، مصرف باتری کمتر و حفظ کسره‌ی اضافه در جملات.
 */
object PersianFastLexicon {
    private val _PRE_RE_1 = Regex("\\s+")
    private class DiacCluster(val ch: Char, val marks: MutableList<Char> = mutableListOf())

    private val DIACRITIC_RE = Regex("[\\u064b-\\u0652\\u0670]")
    private val MARKS_SET = setOf('\u064b', '\u064c', '\u064d', '\u064e', '\u064f', '\u0650', '\u0651', '\u0652', '\u0670')
    private val SHORT_VOWELS = setOf('a', 'e', 'o')
    private val FA_LETTER_TO_CONS: Map<Char, Char> = mapOf(
        'ب' to 'b', 'پ' to 'p', 'ت' to 't', 'ط' to 't', 'ث' to 's', 'س' to 's', 'ص' to 's',
        'ج' to 'j', 'چ' to 'C', 'ح' to 'h', 'ه' to 'h', 'خ' to 'x', 'د' to 'd',
        'ذ' to 'z', 'ز' to 'z', 'ض' to 'z', 'ظ' to 'z', 'ر' to 'r', 'ژ' to 'Z',
        'ش' to 'S', 'غ' to 'q', 'ق' to 'q', 'ف' to 'f', 'ک' to 'k', 'ك' to 'k',
        'گ' to 'g', 'ل' to 'l', 'م' to 'm', 'ن' to 'n', 'و' to 'v', 'ی' to 'y', 'ي' to 'y'
    )

    private val curatedMap: Map<String, String> = hashMapOf(
        "سلام" to "salAm",
        "چِه" to "Ce",
        "چه" to "Ce",
        "ژِه" to "Ze",
        "ژه" to "Ze",
        "جیم" to "jim",
        "اَلِف" to "?alef",
        "بِه" to "be",
        "پِه" to "pe",
        "تِه" to "te",
        "خِه" to "xe",
        "دال" to "dAl",
        "ذال" to "zAl",
        "رِه" to "re",
        "زِه" to "ze",
        "سین" to "sin",
        "شین" to "Sin",
        "صاد" to "sAd",
        "ضاد" to "zAd",
        "عِین" to "?eyn",
        "غِین" to "qeyn",
        "فِه" to "fe",
        "قاف" to "qAf",
        "کاف" to "kAf",
        "گاف" to "gAf",
        "لام" to "lAm",
        "میم" to "mim",
        "نون" to "nun",
        "واو" to "vAv",
        "یِه" to "ye",
        "هَمزه" to "hamze",
        "نیم‌فاصله" to "nimfAsele",
        "بله" to "bale",
        "خیر" to "xeyr",
        "باشه" to "bASe",
        "مرسی" to "mersi",
        "ممنون" to "mamnun",
        "سپاس" to "sepAs",
        "لطفاً" to "lotfan",
        "لطفا" to "lotfan",
        "حتماً" to "hatman",
        "حتما" to "hatman",
        "ببخشید" to "bebaxSid",
        "خوب" to "xub",
        "عالی" to "Ali",
        "تنظیمات" to "tanzimAt",
        "بازگشت" to "bAzgaSt",
        "تایید" to "tAyid",
        "تأیید" to "tAyid",
        "لغو" to "laqv",
        "انصراف" to "enserAf",
        "جستجو" to "jostoju",
        "حذف" to "hazf",
        "بیشتر" to "biStar",
        "ارسال" to "ersAl",
        "ذخیره" to "zaxire",
        "توقف" to "tavaqof",
        "پخش" to "paxS",
        "شروع" to "Soru?",
        "خروج" to "xoruj",
        "صفحه" to "safhe",
        "دکمه" to "dokme",
        "اعلان" to "e?lAn",
        "اعلان‌ها" to "e?lAnhA",
        "پیام" to "payAm",
        "پیام‌ها" to "payAmhA",
        "تلفن" to "telefon",
        "تماس" to "tamAs",
        "شماره" to "SomAre",
        "ساعت" to "sA?at",
        "دقیقه" to "daqiqe",
        "ثانیه" to "sAniye",
        "درصد" to "darsad",
        "باتری" to "bAtri",
        "شارژ" to "SArZ",
        "شارژر" to "SArZer",
        "صدا" to "sedA",
        "سرعت" to "sor?at",
        "گزینه" to "gozine",
        "فهرست" to "fehrest",
        "منو" to "meno",
        "بعدی" to "ba?di",
        "قبلی" to "qabli",
        "اصلی" to "asli",
        "فعال" to "fa?Al",
        "غیرفعال" to "qeyrefa?Al",
        "روشن" to "roSan",
        "خاموش" to "xAmuS",
        "بستن" to "bastan",
        "ویرایش" to "virAyeS",
        "کپی" to "kopi",
        "اشتراک" to "eSterAk",
        "دانلود" to "dAnlod",
        "برنامه" to "barnAme",
        "پوشه" to "puSe",
        "فایل" to "fAyl",
        "متن" to "matn",
        "عکس" to "aks",
        "تصویر" to "tasvir",
        "ویدیو" to "vidiyo",
        "دوربین" to "durbin",
        "گالری" to "gAleri",
        "تقویم" to "taqvim",
        "تاریخ" to "tArix",
        "اینترنت" to "internet",
        "وای‌فای" to "vAyfAy",
        "بلوتوث" to "bolutus",
        "تلگرام" to "telegrAm",
        "واتساپ" to "vAtsAp",
        "اینستاگرام" to "instAgrAm",
        "گوگل" to "gugel",
        "اندروید" to "androyd",
        "کانال" to "kAnAl",
        "گروه" to "goruh",
        "پروفایل" to "porofAyl",
        "ورود" to "vorud",
        "ثبت" to "sabt",
        "ادامه" to "edAme",
        "شخصی" to "Saxsi",
        "عمومی" to "omumi",
        "امنیت" to "amniyat",
        "حریم" to "harim",
        "زبان" to "zabAn",
        "فارسی" to "fArsi",
        "انگلیسی" to "engelisi",
        "دیکشنری" to "dikSeneri",
        "راوی‌یار" to "rAviyAr",
        "لدا" to "ledA",
        "مانا" to "mAnA",
        "تومان" to "tomAn",
        "ریال" to "riyAl",
        "مگابایت" to "megAbAyt",
        "گیگابایت" to "gigAbAyt",
        "کیلوبایت" to "kilobAyt",
        "صفر" to "sefr",
        "یک" to "yek",
        "دو" to "do",
        "سه" to "se",
        "چهار" to "CahAr",
        "پنج" to "panj",
        "شش" to "SeS",
        "هفت" to "haft",
        "هشت" to "haSt",
        "ده" to "dah",
        "یازده" to "yAzdah",
        "دوازده" to "davAzdah",
        "سیزده" to "sizdah",
        "چهارده" to "CahArdah",
        "پانزده" to "pAnzdah",
        "شانزده" to "SAnzdah",
        "هفده" to "hefdah",
        "هجده" to "hejdah",
        "نوزده" to "nuzdah",
        "بیست" to "bist",
        "سی" to "si",
        "چهل" to "Cehel",
        "پنجاه" to "panjAh",
        "شصت" to "Sast",
        "هفتاد" to "haftAd",
        "هشتاد" to "haStAd",
        "نود" to "navad",
        "صد" to "sad",
        "هزار" to "hezAr",
        "میلیون" to "milyun",
        "میلیارد" to "milyArd",
        "نقطه" to "noqte",
        "ویرگول" to "virgul",
        "پرانتز" to "parAntez",
        "ستاره" to "setAre",
        "هشتگ" to "haStag",
        "فاصله" to "fAsele",
    )

    @Volatile
    private var activeLexicon: Map<String, String> = curatedMap
    @Volatile
    private var assetsLoaded: Boolean = false
    private val loadLock = Any()

    fun loadFromAssets(ctx: Context) {
        if (assetsLoaded) return
        synchronized(loadLock) {
            if (assetsLoaded) return
            try {
                val merged = HashMap<String, String>(18_000)
                ctx.applicationContext.assets.open("fa_lexicon.tsv").use { stream ->
                    BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { br ->
                        br.forEachLine { line ->
                            val tab = line.indexOf('\t')
                            if (tab > 0 && tab + 1 < line.length) {
                                val w = line.substring(0, tab).trim().replace('ي', 'ی').replace('ك', 'ک')
                                val r = line.substring(tab + 1).trim()
                                if (w.isNotEmpty() && r.isNotEmpty()) merged[w] = r
                            }
                        }
                    }
                }
                // اولویت بالاتر با واژه‌ها و حروف صفحه‌کلید اختصاصی راوی‌یار
                merged.putAll(curatedMap)
                activeLexicon = merged
                assetsLoaded = true
            } catch (_: Exception) {
                assetsLoaded = true
            }
        }
    }

    fun hasDiacritics(word: String): Boolean = DIACRITIC_RE.containsMatchIn(word)
    fun stripDiacritics(word: String): String = DIACRITIC_RE.replace(word, "")

    fun applyDiacriticsToRepr1(rawWord: String, baseRepr1: String): String {
        if (rawWord.isEmpty() || !hasDiacritics(rawWord)) return baseRepr1

        var tanvinTail = ""
        var workWord = rawWord
        if ('\u064b' in workWord) {
            when {
                workWord.endsWith("ا\u064b") || workWord.endsWith("\u064bا") -> {
                    workWord = workWord.dropLast(2); tanvinTail = "an"
                }
                workWord.endsWith("\u064b") -> {
                    workWord = workWord.dropLast(1); tanvinTail = "an"
                }
            }
        }

        val clusters = mutableListOf<DiacCluster>()
        for (ch in workWord) {
            if (ch in MARKS_SET) {
                if (clusters.isNotEmpty()) clusters.last().marks.add(ch)
            } else {
                clusters.add(DiacCluster(ch))
            }
        }
        if (clusters.isEmpty()) return baseRepr1

        var stem = baseRepr1.replace("-", "").replace("$", "S")
        if (tanvinTail.isNotEmpty() && stem.endsWith("A") && stem.length >= 2) {
            stem = stem.dropLast(1)
        }

        val out = stem.toMutableList()
        var pos = 0
        for ((idx, cluster) in clusters.withIndex()) {
            val ch = cluster.ch
            val marks = cluster.marks
            if (marks.isEmpty()) {
                val cand = FA_LETTER_TO_CONS[ch]
                if (cand != null) {
                    val lim = minOf(out.size, pos + 3)
                    for (scan in pos until lim) {
                        if (out[scan] == cand) { pos = scan + 1; break }
                    }
                }
                continue
            }

            val cand = FA_LETTER_TO_CONS[ch]
            var target = -1
            if (cand != null) {
                val lo = maxOf(0, pos - 1)
                val hi = minOf(out.size, pos + 4)
                for (scan in lo until hi) {
                    if (out[scan] == cand) { target = scan; break }
                }
            }
            if (target < 0 && idx == 0 && (ch == 'ا' || ch == 'آ' || ch == 'أ' || ch == 'إ' || ch == 'ع' || ch == 'ء')) {
                target = -2
            }

            val hasShadda = '\u0651' in marks
            val hasSukun = '\u0652' in marks
            val vowel: String? = when {
                '\u064e' in marks -> "a"
                '\u0650' in marks -> "e"
                '\u064f' in marks -> "o"
                '\u064c' in marks -> "on"
                '\u064d' in marks -> "en"
                else -> null
            }

            if (target == -2) {
                if (vowel != null) {
                    if (out.isNotEmpty() && (out[0] in SHORT_VOWELS || out[0] == 'A')) {
                        out[0] = vowel[0]
                        for (vi in 1 until vowel.length) out.add(vi, vowel[vi])
                    } else {
                        for (vi in vowel.indices) out.add(vi, vowel[vi])
                    }
                    pos = vowel.length
                }
                continue
            }
            if (target < 0) continue

            val consChar = out[target]
            val consEnd = if (hasShadda) {
                if (target + 1 < out.size && out[target + 1] == consChar) target + 1
                else { out.add(target + 1, consChar); target + 1 }
            } else target

            val after = consEnd + 1
            if (hasSukun) {
                if (after < out.size && out[after] in SHORT_VOWELS) out.removeAt(after)
            } else if (vowel != null) {
                if (after < out.size && out[after] in SHORT_VOWELS) {
                    out[after] = vowel[0]
                    for (vi in 1 until vowel.length) out.add(after + vi, vowel[vi])
                } else {
                    for (vi in vowel.indices) out.add(after + vi, vowel[vi])
                }
                pos = after + vowel.length
            } else {
                pos = after
            }
        }

        var res = out.joinToString("")
        if (tanvinTail.isNotEmpty() && !res.endsWith(tanvinTail)) {
            if (res.isNotEmpty() && (res.last() in SHORT_VOWELS || res.last() == 'A')) {
                res = res.dropLast(1)
            }
            res += tanvinTail
        }
        return res
    }

    private fun lookupWordStem(rawTok: String, lex: Map<String, String>): String? {
        val norm = rawTok.replace('ي', 'ی').replace('ك', 'ک')
        lex[norm]?.let { return it }
        if (hasDiacritics(norm)) {
            val bare = stripDiacritics(norm)
            lex[bare]?.let { base -> return applyDiacriticsToRepr1(norm, base) }
        }
        return null
    }

    fun lookupSingleWord(chunk: String): String? {
        val w = chunk.trim()
        if (w.isEmpty() || w.indexOf(' ') >= 0) return null
        return lookupWordStem(w, activeLexicon)
    }

    private fun extractEzafeSuffix(g2pToken: String, targetStem: String): String {
        val rawEz = when {
            g2pToken.endsWith("-ye") && g2pToken.length > 3 -> "-ye"
            g2pToken.endsWith("-e") && g2pToken.length > 2 -> "-e"
            else -> return ""
        }
        val lastCh = targetStem.lastOrNull() ?: return rawEz
        return if (rawEz == "-e" && (lastCh == 'a' || lastCh == 'A' || lastCh == 'e' || lastCh == 'o' || lastCh == 'i' || lastCh == 'u')) {
            "-ye"
        } else rawEz
    }

    fun phonemizeSpan(
        span: String,
        allowZeroG2p: Boolean = true,
        g2pLookup: (String) -> String
    ): String {
        val tokens = span.trim().split(_PRE_RE_1).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return ""
        val lex = activeLexicon

        val resolvedStems = Array<String?>(tokens.size) { i ->
            when {
                tokens[i] == "و" -> if (i == 0) "va" else "o"
                else -> lookupWordStem(tokens[i], lex)
            }
        }

        // لایه ۱: مسیر سریع بدون G2P (برای تک‌کلمه‌ها، منوهای TalkBack و عبارات تماماً شناخته‌شده)
        if (allowZeroG2p && resolvedStems.all { it != null }) {
            return resolvedStems.joinToString(" ") { it!! }
        }

        val unknownCount = resolvedStems.count { it == null }

        // لایه ۲: در جملات بلند عمدتاً شناخته‌شده، G2P فقط روی قطعات ناشناخته اجرا شود (کاهش شدید مصرف باتری)
        if (allowZeroG2p && tokens.size > 4 && unknownCount * 100 <= tokens.size * 45) {
            return phonemizeUnknownChunksOnly(tokens, resolvedStems, g2pLookup)
        }

        // لایه ۳: اجرای یک‌باره G2P برای حفظ کسره‌ی اضافه (-e/-ye) همراه با اعمال ریشه‌ی دقیق واژه‌نامه و اعراب
        val cleanTokens = tokens.map { if (hasDiacritics(it)) stripDiacritics(it) else it }
        val fullRepr1 = g2pLookup(cleanTokens.joinToString(" ")).trim()
        if (fullRepr1.isEmpty()) return ""
        val rTokens = fullRepr1.split(_PRE_RE_1).filter { it.isNotEmpty() }

        if (rTokens.size == tokens.size) {
            val out = ArrayList<String>(tokens.size)
            for (i in tokens.indices) {
                val tok = tokens[i]
                val rawR = rTokens[i]
                if (tok == "و") {
                    out.add(if (i == 0) "va" else "o")
                    continue
                }
                val lexStem = resolvedStems[i]
                val finalR = when {
                    lexStem != null -> {
                        val nextIsWa = i + 1 < tokens.size && tokens[i + 1] == "و"
                        val ez = if (nextIsWa) "" else extractEzafeSuffix(rawR, lexStem)
                        lexStem + ez
                    }
                    hasDiacritics(tok) -> applyDiacriticsToRepr1(tok, rawR)
                    else -> rawR
                }
                out.add(finalR)
            }
            return out.joinToString(" ")
        }

        return if (allowZeroG2p) phonemizeUnknownChunksOnly(tokens, resolvedStems, g2pLookup) else fullRepr1
    }

    private fun phonemizeUnknownChunksOnly(
        tokens: List<String>,
        resolvedStems: Array<String?>,
        g2pLookup: (String) -> String
    ): String {
        val out = ArrayList<String>(tokens.size)
        val buf = ArrayList<String>()

        fun flushBuf() {
            if (buf.isEmpty()) return
            val cleanBuf = buf.map { if (hasDiacritics(it)) stripDiacritics(it) else it }
            val repr1 = g2pLookup(cleanBuf.joinToString(" ")).trim()
            if (repr1.isNotEmpty()) {
                val rToks = repr1.split(_PRE_RE_1).filter { it.isNotEmpty() }
                if (rToks.size == buf.size) {
                    for (j in buf.indices) {
                        out.add(if (hasDiacritics(buf[j])) applyDiacriticsToRepr1(buf[j], rToks[j]) else rToks[j])
                    }
                } else {
                    out.add(repr1)
                }
            }
            buf.clear()
        }

        for (i in tokens.indices) {
            val st = resolvedStems[i]
            if (st != null) {
                flushBuf()
                out.add(st)
            } else {
                buf.add(tokens[i])
            }
        }
        flushBuf()
        return out.joinToString(" ").trim()
    }
}
