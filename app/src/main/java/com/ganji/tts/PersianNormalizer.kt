package com.ganji.tts

object PersianNormalizer {
    private val _PRE_RE_1 = Regex("(\\?!|!\\?)+")
    private val _PRE_RE_2 = Regex("\\?{2,}")
    private val _PRE_RE_3 = Regex("!{2,}")
    private val _PRE_RE_4 = Regex("\\.{2,}|…+")
    private val _PRE_RE_5 = Regex("(?<=\\d)(?=[\\u0600-\\u06FF])")
    private val _PRE_RE_6 = Regex("(?<=[\\u0600-\\u06FF])(?=\\d)")
    private val _PRE_RE_7 = Regex("\\+98\\s*9(\\d{2})[-\\s]?(\\d{3})[-\\s]?(\\d{4})")
    private val _PRE_RE_8 = Regex("(?<!\\d)09(\\d{2})[-\\s]?(\\d{3})[-\\s]?(\\d{4})(?!\\d)")
    private val _PRE_RE_9 = Regex("(?<=\\d)[,٬](?=\\d{3}(?!\\d))")
    private val _PRE_RE_10 = Regex("(?<!\\d)(\\d{4})/(\\d{1,2})/(\\d{1,2})(?!\\d)")
    private val _PRE_RE_11 = Regex("(?<!\\d)(\\d{1,2})/(\\d{1,2})/(\\d{4})(?!\\d)")
    private val _PRE_RE_12 = Regex("ساعت\\s+(\\d{1,2}):(\\d{2})(?!\\d)")
    private val _PRE_RE_13 = Regex("(?<!\\d)(\\d{1,2}):(\\d{2})(?!\\d)")
    private val _PRE_RE_14 = Regex("(?<!\\d)(\\d+(?:[.٫]\\d+)?)\\s*[%٪]")
    private val _PRE_RE_15 = Regex("[%٪]\\s*(\\d+(?:[.٫]\\d+)?)(?!\\d)")
    private val _PRE_RE_16 = Regex("(?<![\\d\\w\\u0600-\\u06FF])-(\\d+(?:[.٫]\\d+)?)")
    private val _PRE_RE_17 = Regex("(?<!\\d)(\\d+)[.٫](\\d+)(?!\\d)")
    private val _PRE_RE_18 = Regex("\\d+")
    private val _PRE_RE_19 = Regex("[^\\u0600-\\u06FF\\u200C A-Za-z.,!?;:…\\n-]")
    private val _PRE_RE_20 = Regex("[ \\t]+")
    private val ones = arrayOf("", "یک", "دو", "سه", "چهار", "پنج", "شش", "هفت", "هشت", "نه")
    private val teens = arrayOf("ده", "یازده", "دوازده", "سیزده", "چهارده", "پانزده", "شانزده", "هفده", "هجده", "نوزده")
    private val tens = arrayOf("", "", "بیست", "سی", "چهل", "پنجاه", "شصت", "هفتاد", "هشتاد", "نود")
    private val hundreds = arrayOf("", "صد", "دویست", "سیصد", "چهارصد", "پانصد", "ششصد", "هفتصد", "هشتصد", "نهصد")
    private val scales = arrayOf("", "هزار", "میلیون", "میلیارد", "تریلیون")
    private val months = arrayOf("", "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور", "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند")

    fun normalize(input: String): String {
        var s = input.replace('ي', 'ی').replace('ك', 'ک').replace('ة', 'ه')
            .replace('ؤ', 'و').replace('،', ',').replace('؛', ';').replace('؟', '?')
        s = toAsciiDigits(s)
        s = s.replace(_PRE_RE_1, "?!").replace(_PRE_RE_2, "?")
            .replace(_PRE_RE_3, "!").replace(_PRE_RE_4, "…")
        // جداسازی عدد چسبیده به حروف فارسی (مثل 100مگابایت -> 100 مگابایت)
        s = _PRE_RE_5.replace(s, " ")
        s = _PRE_RE_6.replace(s, " ")
        // شماره‌های موبایل و تلفن ایران (خوانش طبیعی گروهی به جای میلیارد)
        s = _PRE_RE_7.replace(s) { m ->
            "مثبت نود و هشت، نهصد و ${numberToPersian(m.groupValues[1].toLong())}، ${numberToPersian(m.groupValues[2].toLong())}، ${m.groupValues[3].map { digitWord(it) }.joinToString(" ")}"
        }
        s = _PRE_RE_8.replace(s) { m ->
            "صفر نهصد و ${numberToPersian(m.groupValues[1].toLong())}، ${numberToPersian(m.groupValues[2].toLong())}، ${m.groupValues[3].map { digitWord(it) }.joinToString(" ")}"
        }
        s = _PRE_RE_9.replace(s, "")

        s = _PRE_RE_10.replace(s) { m ->
            val y = m.groupValues[1].toLong(); val mo = m.groupValues[2].toInt(); val d = m.groupValues[3].toInt()
            if (mo in 1..12 && d in 1..31) "${numberToPersian(d.toLong())}ِ ${months[mo]}ِ ${numberToPersian(y)}" else m.value
        }
        s = _PRE_RE_11.replace(s) { m ->
            val d = m.groupValues[1].toInt(); val mo = m.groupValues[2].toInt(); val y = m.groupValues[3].toLong()
            if (mo in 1..12 && d in 1..31) "${numberToPersian(d.toLong())}ِ ${months[mo]}ِ ${numberToPersian(y)}" else m.value
        }
        s = _PRE_RE_12.replace(s) { m ->
            formatTime(m.groupValues[1].toInt(), m.groupValues[2].toInt())
        }
        s = _PRE_RE_13.replace(s) { m ->
            val h = m.groupValues[1].toInt(); val mi = m.groupValues[2].toInt()
            if (h in 0..23 && mi in 0..59) formatTime(h, mi) else m.value
        }
        s = _PRE_RE_14.replace(s) { "${decOrInt(it.groupValues[1])} درصد" }
        s = _PRE_RE_15.replace(s) { "${decOrInt(it.groupValues[1])} درصد" }
        s = _PRE_RE_16.replace(s) { "منفی ${decOrInt(it.groupValues[1])}" }
        s = _PRE_RE_17.replace(s) {
            "${numberToPersian(it.groupValues[1].toLongOrNull() ?: 0L)} ممیز ${fracToPersian(it.groupValues[2])}"
        }
        s = _PRE_RE_18.replace(s) { m ->
            val raw = m.value
            if ((raw.length >= 4 && raw.startsWith("0")) || raw.length > 14) {
                raw.map { digitWord(it) }.joinToString(" ")
            } else numberToPersian(raw.toLongOrNull() ?: 0L)
        }
        s = s.replace("+", " به علاوه ").replace("=", " مساوی ").replace("×", " ضربدر ")
            .replace("÷", " تقسیم بر ").replace("°", " درجه ").replace("\$", " دلار ")
            .replace("€", " یورو ").replace("%", " درصد ").replace("٪", " درصد ")
        s = s.replace(_PRE_RE_19, " ")
        return s.replace(_PRE_RE_20, " ").trim()
    }

    private fun toAsciiDigits(s: String) = buildString(s.length) {
        for (c in s) append(when (c) {
            in '۰'..'۹' -> ('0'.code + (c.code - '۰'.code)).toChar()
            in '٠'..'٩' -> ('0'.code + (c.code - '٠'.code)).toChar()
            else -> c
        })
    }

    private fun formatTime(h: Int, m: Int) = if (m == 0) {
        "ساعت ${numberToPersian(h.toLong())}"
    } else {
        "ساعت ${numberToPersian(h.toLong())} و ${numberToPersian(m.toLong())} دقیقه"
    }

    private fun decOrInt(raw: String): String {
        val c = raw.replace('٫', '.')
        return if ('.' in c) {
            val p = c.split('.')
            "${numberToPersian(p[0].toLongOrNull() ?: 0L)} ممیز ${fracToPersian(p[1])}"
        } else numberToPersian(c.toLongOrNull() ?: 0L)
    }

    private fun fracToPersian(f: String) = if (f.startsWith("0") || f.length > 3) {
        f.map { digitWord(it) }.joinToString(" ")
    } else numberToPersian(f.toLongOrNull() ?: 0L)

    private fun digitWord(c: Char) = when (c) {
        '0' -> "صفر"; '1' -> "یک"; '2' -> "دو"; '3' -> "سه"; '4' -> "چهار"
        '5' -> "پنج"; '6' -> "شش"; '7' -> "هفت"; '8' -> "هشت"; '9' -> "نه"; else -> ""
    }

    fun numberToPersian(num: Long): String {
        if (num == 0L) return "صفر"
        if (num < 0L) return "منفی ${numberToPersian(-num)}"
        val parts = ArrayList<String>(); var n = num; var idx = 0
        while (n > 0 && idx < scales.size) {
            val c = (n % 1000).toInt()
            if (c > 0) {
                val t = threeDigits(c)
                parts.add(0, when { idx == 0 -> t; idx == 1 && c == 1 -> "هزار"; else -> "$t ${scales[idx]}" })
            }
            n /= 1000; idx++
        }
        return parts.joinToString(" و ")
    }

    private fun threeDigits(n: Int): String {
        val h = n / 100; val rem = n % 100; val p = ArrayList<String>()
        if (h > 0) p.add(hundreds[h])
        if (rem in 10..19) p.add(teens[rem - 10]) else {
            if (rem / 10 > 0) p.add(tens[rem / 10])
            if (rem % 10 > 0) p.add(ones[rem % 10])
        }
        return p.joinToString(" و ")
    }
}
