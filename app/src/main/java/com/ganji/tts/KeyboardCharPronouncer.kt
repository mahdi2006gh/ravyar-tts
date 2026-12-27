package com.ganji.tts

/**
 * اصلاح خوانش تک‌حرف و تک‌نماد هنگام تایپ با صفحه‌کلید (مثلاً «و» -> «واو»).
 * فقط زمانی فعال می‌شود که کل متن ورودی دقیقاً یک کاراکتر باشد و با جملات عادی هیچ تداخلی ندارد.
 */
object KeyboardCharPronouncer {
    private val FA_CHARS: Map<Char, String> = mapOf(
        'ا' to "اَلِف",
        'آ' to "آ با کُلاه",
        'أ' to "اَلِف هَمزه‌دار",
        'إ' to "اَلِف زیرهَمزه",
        'ب' to "بِه",
        'پ' to "پِه",
        'ت' to "تِه",
        'ث' to "ثِه سه‌نقطه",
        'ج' to "جیم",
        'چ' to "چِه",
        'ح' to "حِه جیمی",
        'خ' to "خِه",
        'د' to "دال",
        'ذ' to "ذال",
        'ر' to "رِه",
        'ز' to "زِه",
        'ژ' to "ژِه",
        'س' to "سین",
        'ش' to "شین",
        'ص' to "صاد",
        'ض' to "ضاد",
        'ط' to "طای دسته‌دار",
        'ظ' to "ظای دسته‌دار",
        'ع' to "عِین",
        'غ' to "غِین",
        'ف' to "فِه",
        'ق' to "قاف",
        'ک' to "کاف",
        'ك' to "کاف",
        'گ' to "گاف",
        'ل' to "لام",
        'م' to "میم",
        'ن' to "نون",
        'و' to "واو",
        'ؤ' to "واو هَمزه‌دار",
        'ه' to "هِه دوچشم",
        'ة' to "تای گِرد",
        'ۀ' to "هِه با هَمزه",
        'ی' to "یِه",
        'ي' to "یِه",
        'ئ' to "یِه هَمزه‌دار",
        'ء' to "هَمزه",
        '\u200C' to "نیم‌فاصله",
        '\u064E' to "فَتحه",
        '\u0650' to "کَسره",
        '\u064F' to "ضَمّه",
        '\u0651' to "تَشدید",
        '\u0652' to "ساکِن",
        '\u064B' to "تَنوین نَصب",
        '\u064D' to "تَنوین جَر",
        '\u064C' to "تَنوین رَفع",
        '\u0640' to "کِشیده"
    )

    private val FA_PUNCT: Map<Char, String> = mapOf(
        '.' to "نقطه",
        ',' to "ویرگول",
        '،' to "ویرگول",
        '?' to "علامت سوال",
        '؟' to "علامت سوال",
        '!' to "علامت تعجب",
        ':' to "دونقطه",
        ';' to "نقطه‌ویرگول",
        '؛' to "نقطه‌ویرگول",
        '-' to "خط تیره",
        '_' to "خط زیر",
        '/' to "اِسلَش",
        '\\' to "بَک‌اِسلَش",
        '@' to "اَت ساین",
        '#' to "هَشتَگ",
        '%' to "درصد",
        '٪' to "درصد",
        '+' to "به علاوه",
        '=' to "مساوی",
        '*' to "ستاره",
        '(' to "پرانتز باز",
        ')' to "پرانتز بسته",
        '[' to "کروشه باز",
        ']' to "کروشه بسته",
        '«' to "گیومه باز",
        '»' to "گیومه بسته",
        '"' to "نقل‌قول"
    )

    fun transform(text: String, defaultLang: String): String {
        if (text.isEmpty()) return text
        if (text.length == 1 && text[0] == '\u200C') return "نیم‌فاصله"

        val trimmed = text.trim()
        if (trimmed.length != 1) return text

        val ch = trimmed[0]
        if (ch in '0'..'9' || ch in '۰'..'۹' || ch in '٠'..'٩') return text

        FA_CHARS[ch]?.let { return it }

        if (defaultLang.equals("en", ignoreCase = true)) return text
        return FA_PUNCT[ch] ?: text
    }
}
