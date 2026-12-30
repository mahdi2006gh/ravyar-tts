package com.ganji.tts

import android.content.Context

object CillaNormalizer {
    private val _PRE_RE_1 = Regex("""\s+([.،؛؟!:])""")
    private const val ZWNJ = '\u200C'
    private val ONES = arrayOf("صفر", "یک", "دو", "سه", "چهار", "پنج", "شش", "هفت", "هشت", "نه")
    private val TEENS = arrayOf("ده", "یازده", "دوازده", "سیزده", "چهارده", "پانزده", "شانزده", "هفده", "هجده", "نوزده")
    private val TENS = arrayOf("", "", "بیست", "سی", "چهل", "پنجاه", "شصت", "هفتاد", "هشتاد", "نود")
    private val HUNDREDS = arrayOf("", "صد", "دویست", "سیصد", "چهارصد", "پانصد", "ششصد", "هفتصد", "هشتصد", "نهصد")
    private val JALALI_MONTHS = arrayOf(
        "", "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
        "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند"
    )
    private val CHAR_FOLD = mapOf(
        'ي' to 'ی', 'ى' to 'ی', 'ۍ' to 'ی', 'ې' to 'ی',
        'ك' to 'ک', 'ڪ' to 'ک',
        'ة' to 'ه', 'ۀ' to 'ه', 'ۂ' to 'ه',
        'أ' to 'ا', 'إ' to 'ا', 'ٱ' to 'ا', 'ٲ' to 'ا', 'ٳ' to 'ا',
        'ؤ' to 'و',
        ',' to '،', ';' to '؛', '?' to '؟'
    )
    private val ALLOWED: Set<Char> = ("آابپتثجچحخدذرزژسشصضطظعغفقکگلمنوهیئ" + ZWNJ + " .،؛؟!:").toSet()
    private val CARD_RE = Regex("""\b(\d{4})[-\s]?(\d{4})[-\s]?(\d{4})[-\s]?(\d{4})\b""")
    private val DATE_RE = Regex("""\b(1[34]\d{2})[/\-](0?[1-9]|1[0-2])[/\-](0?[1-9]|[12]\d|3[01])\b""")
    private val TIME_RE = Regex("""\b(\d{1,2}):(\d{2})\b(?:\s*دقیقه)?""")
    private val OTP_RE = Regex("""((?:کد|رمز|شماره\s*پیگیری)(?:\s+\S+){0,2})\s+(\d{4,8})\b""")
    private val COMMA_NUM_RE = Regex("""\b(\d{1,3}(?:[,٬]\d{3})+)\b""")
    private val DECIMAL_RE = Regex("""\b(\d+)[.٫](\d{1,3})\b""")
    private val PERCENT_RE = Regex("""(\d+)\s*[%٪]""")
    private val INT_RE = Regex("""\b(\d+)\b""")
    private val MULTI_SPACE_RE = Regex("""\s+""")
    private val SENT_SPLIT_RE = Regex("""(?<=[.!؟])\s+""")
    private val CLAUSE_SPLIT_RE = Regex("""(?<=[،؛:])\s+""")

    private fun toAsciiDigits(s: String): String = buildString(s.length) {
        for (ch in s) {
            when (ch) {
                in '۰'..'۹' -> append(('0'.code + (ch.code - '۰'.code)).toChar())
                in '٠'..'٩' -> append(('0'.code + (ch.code - '٠'.code)).toChar())
                else -> append(ch)
            }
        }
    }

    private fun intToFa(numInput: Long): String {
        if (numInput < 0L) return "منفی " + intToFa(-numInput)
        if (numInput < 10L) return ONES[numInput.toInt()]
        if (numInput < 20L) return TEENS[(numInput - 10L).toInt()]
        if (numInput < 100L) {
            val t = (numInput / 10L).toInt(); val o = (numInput % 10L).toInt()
            return if (o == 0) TENS[t] else "${TENS[t]} و ${ONES[o]}"
        }
        if (numInput < 1000L) {
            val h = (numInput / 100L).toInt(); val rem = numInput % 100L
            return if (rem == 0L) HUNDREDS[h] else "${HUNDREDS[h]} و ${intToFa(rem)}"
        }
        var n = numInput
        val parts = mutableListOf<String>()
        val scales = listOf(1_000_000_000_000L to "تریلیون", 1_000_000_000L to "میلیارد", 1_000_000L to "میلیون", 1_000L to "هزار")
        for ((scale, name) in scales) {
            val q = n / scale; n %= scale
            if (q > 0L) {
                if (scale == 1_000L && q == 1L) parts.add(name) else parts.add("${intToFa(q)} $name")
            }
        }
        if (n > 0L) parts.add(intToFa(n))
        return parts.joinToString(" و ")
    }

    private fun digitsSpoken(digits: String): String =
        digits.mapNotNull { ch -> if (ch in '0'..'9') ONES[ch - '0'] else null }.joinToString(" ")

    fun prepareChunks(context: Context, raw: String, maxChars: Int = 155): List<String> {
        if (raw.isBlank()) return emptyList()
        var t = CustomDictionary.apply(context, raw)
        t = toAsciiDigits(t)
            .replace("\r\n", ". ").replace("\n", ". ")
            .replace("\u200E", "").replace("\u200F", "")
            .replace("\u202A", "").replace("\u202B", "").replace("\u202C", "")
            .replace("\uFEFF", "").replace("\u0640", "")
            .filter { ch -> ch !in '\u064B'..'\u065F' && ch != '\u0670' }
        t = buildString(t.length) { for (ch in t) append(CHAR_FOLD[ch] ?: ch) }
        t = CARD_RE.replace(t) { m -> (1..4).joinToString("، ") { digitsSpoken(m.groupValues[it]) } }
        t = DATE_RE.replace(t) { m ->
            val y = m.groupValues[1].toLongOrNull() ?: 0L
            val mo = m.groupValues[2].toIntOrNull() ?: 0
            val d = m.groupValues[3].toLongOrNull() ?: 0L
            if (mo in 1..12) "${intToFa(d)} ${JALALI_MONTHS[mo]} ${intToFa(y)}" else m.value
        }
        t = TIME_RE.replace(t) { m ->
            val h = m.groupValues[1].toLongOrNull() ?: 0L
            val mi = m.groupValues[2].toLongOrNull() ?: 0L
            if (mi == 0L) intToFa(h) else "${intToFa(h)} و ${intToFa(mi)} دقیقه"
        }
        t = OTP_RE.replace(t) { m -> "${m.groupValues[1]} " + m.groupValues[2].map { ONES[it - '0'] }.joinToString("، ") }
        t = COMMA_NUM_RE.replace(t) { m ->
            val clean = m.groupValues[1].replace(",", "").replace("٬", "")
            clean.toLongOrNull()?.let { intToFa(it) } ?: digitsSpoken(clean)
        }
        t = DECIMAL_RE.replace(t) { m ->
            val a = m.groupValues[1].toLongOrNull(); val b = m.groupValues[2].toLongOrNull()
            if (a != null && b != null) "${intToFa(a)} ممیز ${intToFa(b)}" else m.value
        }
        t = PERCENT_RE.replace(t) { m -> m.groupValues[1].toLongOrNull()?.let { "${intToFa(it)} درصد" } ?: m.value }
        t = INT_RE.replace(t) { m ->
            val s = m.groupValues[1]
            if (s.length > 12 || (s.length > 1 && s.startsWith("0"))) digitsSpoken(s)
            else s.toLongOrNull()?.let { intToFa(it) } ?: digitsSpoken(s)
        }
        val cleaned = MULTI_SPACE_RE.replace(
            buildString(t.length) { for (ch in t) append(if (ch in ALLOWED) ch else ' ') },
            " ",
        ).replace(" $ZWNJ", " ").replace("$ZWNJ ", " ")
            .replace(_PRE_RE_1, "$1").trim()
        if (cleaned.isEmpty()) return emptyList()
        val pieces = mutableListOf<String>()
        for (sent in SENT_SPLIT_RE.split(cleaned)) {
            val s = sent.trim()
            if (s.isEmpty()) continue
            if (s.length <= maxChars) {
                pieces.add(ensureDot(s))
            } else {
                var cur = StringBuilder()
                for (clause in CLAUSE_SPLIT_RE.split(s)) {
                    val c = clause.trim()
                    if (c.isEmpty()) continue
                    if (cur.isNotEmpty() && cur.length + 1 + c.length > maxChars) {
                        pieces.add(ensureDot(cur.toString().trim())); cur = StringBuilder()
                    }
                    if (c.length > maxChars) {
                        for (w in c.split(' ')) {
                            if (cur.isNotEmpty() && cur.length + 1 + w.length > maxChars) {
                                pieces.add(ensureDot(cur.toString().trim())); cur = StringBuilder()
                            }
                            if (cur.isNotEmpty()) cur.append(' ')
                            cur.append(w)
                        }
                    } else {
                        if (cur.isNotEmpty()) cur.append(' ')
                        cur.append(c)
                    }
                }
                if (cur.isNotEmpty()) pieces.add(ensureDot(cur.toString().trim()))
            }
        }
        return pieces.filter { it.isNotEmpty() }
    }

    private fun ensureDot(s: String): String {
        val tr = s.trimEnd('،', '؛', ':', ' ')
        if (tr.isEmpty()) return ""
        return if (tr.last() in setOf('.', '!', '؟')) tr else "$tr."
    }
}
