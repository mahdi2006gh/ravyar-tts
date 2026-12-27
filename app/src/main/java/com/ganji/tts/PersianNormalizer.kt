package com.ganji.tts

object PersianNormalizer {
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
        s = s.replace(Regex("(\\?!|!\\?)+"), "?!").replace(Regex("\\?{2,}"), "?")
            .replace(Regex("!{2,}"), "!").replace(Regex("\\.{2,}|…+"), "…")
        // جداسازی عدد چسبیده به حروف فارسی (مثل 100مگابایت -> 100 مگابایت)
        s = Regex("(?<=\\d)(?=[\\u0600-\\u06FF])").replace(s, " ")
        s = Regex("(?<=[\\u0600-\\u06FF])(?=\\d)").replace(s, " ")
        // شماره‌های موبایل و تلفن ایران (خوانش طبیعی گروهی به جای میلیارد)
        s = Regex("\\+98\\s*9(\\d{2})[-\\s]?(\\d{3})[-\\s]?(\\d{4})").replace(s) { m ->
            "مثبت نود و هشت، نهصد و ${numberToPersian(m.groupValues[1].toLong())}، ${numberToPersian(m.groupValues[2].toLong())}، ${m.groupValues[3].map { digitWord(it) }.joinToString(" ")}"
        }
        s = Regex("(?<!\\d)09(\\d{2})[-\\s]?(\\d{3})[-\\s]?(\\d{4})(?!\\d)").replace(s) { m ->
            "صفر نهصد و ${numberToPersian(m.groupValues[1].toLong())}، ${numberToPersian(m.groupValues[2].toLong())}، ${m.groupValues[3].map { digitWord(it) }.joinToString(" ")}"
        }
        s = Regex("(?<=\\d)[,٬](?=\\d{3}(?!\\d))").replace(s, "")

        s = Regex("(?<!\\d)(\\d{4})/(\\d{1,2})/(\\d{1,2})(?!\\d)").replace(s) { m ->
            val y = m.groupValues[1].toLong(); val mo = m.groupValues[2].toInt(); val d = m.groupValues[3].toInt()
            if (mo in 1..12 && d in 1..31) "${numberToPersian(d.toLong())}ِ ${months[mo]}ِ ${numberToPersian(y)}" else m.value
        }
        s = Regex("(?<!\\d)(\\d{1,2})/(\\d{1,2})/(\\d{4})(?!\\d)").replace(s) { m ->
            val d = m.groupValues[1].toInt(); val mo = m.groupValues[2].toInt(); val y = m.groupValues[3].toLong()
            if (mo in 1..12 && d in 1..31) "${numberToPersian(d.toLong())}ِ ${months[mo]}ِ ${numberToPersian(y)}" else m.value
        }
        s = Regex("ساعت\\s+(\\d{1,2}):(\\d{2})(?!\\d)").replace(s) { m ->
            formatTime(m.groupValues[1].toInt(), m.groupValues[2].toInt())
        }
        s = Regex("(?<!\\d)(\\d{1,2}):(\\d{2})(?!\\d)").replace(s) { m ->
            val h = m.groupValues[1].toInt(); val mi = m.groupValues[2].toInt()
            if (h in 0..23 && mi in 0..59) formatTime(h, mi) else m.value
        }
        s = Regex("(?<!\\d)(\\d+(?:[.٫]\\d+)?)\\s*[%٪]").replace(s) { "${decOrInt(it.groupValues[1])} درصد" }
        s = Regex("[%٪]\\s*(\\d+(?:[.٫]\\d+)?)(?!\\d)").replace(s) { "${decOrInt(it.groupValues[1])} درصد" }
        s = Regex("(?<![\\d\\w\\u0600-\\u06FF])-(\\d+(?:[.٫]\\d+)?)").replace(s) { "منفی ${decOrInt(it.groupValues[1])}" }
        s = Regex("(?<!\\d)(\\d+)[.٫](\\d+)(?!\\d)").replace(s) {
            "${numberToPersian(it.groupValues[1].toLongOrNull() ?: 0L)} ممیز ${fracToPersian(it.groupValues[2])}"
        }
        s = Regex("\\d+").replace(s) { m ->
            val raw = m.value
            if ((raw.length >= 4 && raw.startsWith("0")) || raw.length > 14) {
                raw.map { digitWord(it) }.joinToString(" ")
            } else numberToPersian(raw.toLongOrNull() ?: 0L)
        }
        s = s.replace("+", " به علاوه ").replace("=", " مساوی ").replace("×", " ضربدر ")
            .replace("÷", " تقسیم بر ").replace("°", " درجه ").replace("\$", " دلار ")
            .replace("€", " یورو ").replace("%", " درصد ").replace("٪", " درصد ")
        s = s.replace(Regex("[^\\u0600-\\u06FF\\u200C A-Za-z.,!?;:…\\n-]"), " ")
        return s.replace(Regex("[ \\t]+"), " ").trim()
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
