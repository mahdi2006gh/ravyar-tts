package com.ganji.tts

import android.content.Context

/**
 * پردازشگر تنظیمات خوانش:
 * - تبدیل ایموجی‌ها به فارسی (در صورت فعال بودن)
 * - کنترل سطح خوانش نمادها و علائم نگارشی با حفظ تاریخ‌ها، ساعت‌ها و اعداد اعشاری
 */
object ReadingProcessor {
    private val SYMBOLS_L1 = mapOf(
        '@' to "ات‌ساین",
        '#' to "هشتگ",
        '$' to "دلار",
        '€' to "یورو",
        '£' to "پوند",
        '%' to "درصد",
        '٪' to "درصد",
        '&' to "اند",
        '*' to "ستاره",
        '+' to "به علاوه",
        '=' to "مساوی",
        '×' to "ضربدر",
        '÷' to "تقسیم بر",
        '°' to "درجه",
        '~' to "مد",
        '^' to "توان",
        '|' to "خط عمودی",
        '\\' to "بک‌اسلش",
        '©' to "کپی‌رایت",
        '™' to "نشان تجاری",
        '®' to "ثبت‌شده",
        '<' to "کوچک‌تر از",
        '>' to "بزرگ‌تر از"
    )

    private val SYMBOLS_L2 = mapOf(
        '(' to "پرانتز باز",
        ')' to "پرانتز بسته",
        '[' to "کروشه باز",
        ']' to "کروشه بسته",
        '{' to "آکولاد باز",
        '}' to "آکولاد بسته",
        '«' to "گیومه باز",
        '»' to "گیومه بسته",
        '"' to "نقل‌قول",
        '“' to "نقل‌قول باز",
        '”' to "نقل‌قول بسته",
        '_' to "زیرخط",
        '-' to "خط تیره",
        '–' to "خط تیره",
        '—' to "خط تیره"
    )

    private val SYMBOLS_L3 = mapOf(
        '.' to "نقطه",
        ',' to "ویرگول",
        '،' to "ویرگول",
        ';' to "نقطه‌ویرگول",
        '؛' to "نقطه‌ویرگول",
        '?' to "علامت سوال",
        '؟' to "علامت سوال",
        '!' to "علامت تعجب",
        '…' to "سه‌نقطه"
    )

    private fun isDigitAny(c: Char): Boolean =
        (c in '0'..'9') || (c in '۰'..'۹') || (c in '٠'..'٩')

    fun process(ctx: Context, rawText: String): String {
        if (rawText.isEmpty()) return rawText
        var text = rawText

        if (RavyarPrefs.isReadEmojis(ctx)) {
            text = EmojiDictionary.replaceEmojis(text)
        }

        val level = RavyarPrefs.getPunctuationLevel(ctx)
        if (level <= RavyarPrefs.PUNCT_NONE) return text

        val sb = StringBuilder(text.length + 32)
        val n = text.length
        for (i in 0 until n) {
            val c = text[i]
            val prev = if (i > 0) text[i - 1] else '\u0000'
            val next = if (i + 1 < n) text[i + 1] else '\u0000'
            val betweenDigits = isDigitAny(prev) && isDigitAny(next)

            // محافظت از اسلش داخل تاریخ، دونقطه داخل ساعت، نقطه داخل عدد اعشاری، خط تیره داخل عدد منفی
            if (c == '/' && level >= RavyarPrefs.PUNCT_SYMBOLS) {
                if (betweenDigits) sb.append(c) else sb.append(" اسلش ")
                continue
            }
            if (c == ':' && level >= RavyarPrefs.PUNCT_MEDIUM) {
                if (betweenDigits) sb.append(c) else sb.append(" دونقطه ")
                continue
            }
            if (c == '.' && level >= RavyarPrefs.PUNCT_ALL) {
                if (betweenDigits) sb.append(c) else sb.append(" نقطه ")
                continue
            }
            if (c == '-' && level >= RavyarPrefs.PUNCT_MEDIUM) {
                if (isDigitAny(next) && !isDigitAny(prev)) sb.append(c) else sb.append(" خط تیره ")
                continue
            }

            val rep = when {
                level >= RavyarPrefs.PUNCT_ALL && SYMBOLS_L3.containsKey(c) -> SYMBOLS_L3[c]
                level >= RavyarPrefs.PUNCT_MEDIUM && SYMBOLS_L2.containsKey(c) -> SYMBOLS_L2[c]
                level >= RavyarPrefs.PUNCT_SYMBOLS && SYMBOLS_L1.containsKey(c) -> SYMBOLS_L1[c]
                else -> null
            }
            if (rep != null) {
                sb.append(' ').append(rep).append(' ')
            } else {
                sb.append(c)
            }
        }
        return sb.toString()
    }
}
