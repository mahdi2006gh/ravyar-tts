package com.ganji.tts

/**
 * دیکشنری سبک و کم‌مصرف ایموجی به فارسی (بدون فایل اضافه و با کمترین اشغال رم).
 */
object EmojiDictionary {
    @Volatile private var map: Map<String, String> = hashMapOf(
        // لبخند و احساسات
        "😀" to "لبخند", "😃" to "لبخند شاد", "😄" to "خنده شاد", "😁" to "لبخند پهن",
        "😆" to "خنده زیاد", "😅" to "خنده با عرق", "🤣" to "قهقهه", "😂" to "خنده با اشک",
        "🙂" to "لبخند ملایم", "🙃" to "لبخند وارونه", "😉" to "چشمک", "😊" to "لبخند گرم",
        "😇" to "فرشته", "🥰" to "لبخند عاشقانه", "😍" to "چشم قلبی", "🤩" to "چشم ستاره‌ای",
        "😘" to "بوسه", "😗" to "بوسه", "😚" to "بوسه با لبخند", "😋" to "خوشمزه",
        "😛" to "زبان درآورده", "😜" to "چشمک با زبان", "🤪" to "چهره بامزه", "😝" to "شوخی",
        "🤑" to "چشم دلاری", "🤗" to "آغوش", "🤭" to "دست جلوی دهان", "🤫" to "هیس",
        "🤔" to "در حال فکر", "🤐" to "دهان بسته", "🤨" to "ابرو بالا", "😐" to "بی‌حالت",
        "😑" to "بی‌تفاوت", "😶" to "سکوت", "😏" to "پوزخند", "😒" to "بی‌حوصله",
        "🙄" to "چشم‌غره", "😬" to "دندان روی هم", "😌" to "آرامش", "😔" to "غمگین",
        "😪" to "خواب‌آلود", "😴" to "خوابیده", "😷" to "ماسک", "🤒" to "تب‌دار",
        "🤕" to "سر بانداژشده", "🤢" to "حالت تهوع", "🤮" to "استفراغ", "🤧" to "عطسه",
        "🥵" to "گرمازده", "🥶" to "یخ‌زده", "🥴" to "گیج", "😵" to "سرگیجه",
        "🤯" to "انفجار ذهن", "🤠" to "کلاه کابویی", "🥳" to "جشن", "😎" to "عینک دودی",
        "🤓" to "عینکی", "🧐" to "دقت", "😕" to "گیج", "😟" to "نگران",
        "🙁" to "ناراحت", "☹" to "اخم", "😮" to "متعجب", "😯" to "شگفت‌زده",
        "😲" to "حیرت‌زده", "😳" to "سرخ‌شده", "🥺" to "چشم التماسی", "😦" to "نگران",
        "😨" to "ترسیده", "😰" to "مضطرب", "😥" to "ناراحت با عرق", "😢" to "گریه",
        "😭" to "گریه شدید", "😱" to "جیغ از ترس", "😖" to "کلافه", "😣" to "درمانده",
        "😞" to "ناامید", "😓" to "خسته", "😩" to "بی‌حال", "😫" to "خسته شدید",
        "🥱" to "خمیازه", "😤" to "عصبانی", "😡" to "خشمگین", "😠" to "عصبانی",
        "🤬" to "فحش و عصبانیت", "😈" to "شیطانک خندان", "💀" to "جمجمه", "💩" to "مدفوع خندان",
        "🤡" to "دلقک", "👻" to "روح", "👽" to "آدم‌فضایی", "🤖" to "ربات",
        // دست‌ها و اشارات
        "👋" to "تکان دادن دست", "🤚" to "کف دست", "✋" to "دست بالا", "👌" to "عالی",
        "🤌" to "اشاره دست", "🤏" to "کمی", "✌" to "علامت پیروزی", "🤞" to "آرزوی شانس",
        "🤟" to "دوستت دارم", "🤘" to "علامت راک", "🤙" to "تماس بگیر",
        "👈" to "اشاره به چپ", "👉" to "اشاره به راست", "👆" to "اشاره به بالا", "👇" to "اشاره به پایین",
        "☝" to "اشاره بالا", "👍" to "لایک", "👎" to "دیسلایک", "✊" to "مشت",
        "👊" to "مشت رو به جلو", "👏" to "تشویق", "🙌" to "دست‌های بالا", "👐" to "دست‌های باز",
        "🤲" to "دعا", "🤝" to "دست دادن", "🙏" to "سپاس", "✍" to "نوشتن",
        "💪" to "بازوی قوی", "🧠" to "مغز", "👀" to "چشم‌ها", "👁" to "چشم",
        // قلب‌ها
        "❤" to "قلب قرمز", "🧡" to "قلب نارنجی", "💛" to "قلب زرد", "💚" to "قلب سبز",
        "💙" to "قلب آبی", "💜" to "قلب بنفش", "🖤" to "قلب مشکی", "🤍" to "قلب سفید",
        "🤎" to "قلب قهوه‌ای", "💔" to "قلب شکسته", "❣" to "قلب تعجبی", "💕" to "دو قلب",
        "💞" to "قلب‌های چرخان", "💓" to "تپش قلب", "💗" to "قلب در حال رشد", "💖" to "قلب درخشان",
        "💘" to "قلب تیرخورده", "💝" to "قلب هدیه", "💟" to "قلب",
        // نمادها، وضعیت و ابزار
        "🔥" to "آتش", "✨" to "درخشش", "⭐" to "ستاره", "🌟" to "ستاره درخشان",
        "💫" to "ستاره دنباله‌دار", "⚡" to "صاعقه", "☀" to "خورشید", "🌙" to "ماه",
        "☁" to "ابر", "🌧" to "باران", "❄" to "برف", "🌈" to "رنگین‌کمان",
        "🌸" to "شکوفه", "🌹" to "گل رز", "🌻" to "گل آفتابگردان", "🌷" to "لاله",
        "💐" to "دسته‌گل", "🌱" to "جوانه", "🍀" to "شبدر", "🎉" to "جشن و شادی",
        "🎊" to "کاغذ رنگی", "🎈" to "بادکنک", "🎁" to "هدیه", "🏆" to "جام قهرمانی",
        "🥇" to "مدال طلا", "🥈" to "مدال نقره", "🥉" to "مدال برنز", "🎯" to "هدف",
        "🎵" to "نت موسیقی", "🎶" to "موسیقی", "🎧" to "هدفون", "🎙" to "میکروفون",
        "🎤" to "میکروفون", "🔊" to "بلندگو", "🔇" to "بی‌صدا", "🔔" to "زنگوله",
        "🔕" to "زنگ خاموش", "📢" to "بلندگوی اعلان", "📣" to "اعلان",
        "📱" to "گوشی موبایل", "💻" to "لپ‌تاپ", "🖥" to "کامپیوتر", "⌨" to "کیبورد",
        "📷" to "دوربین", "🎥" to "دوربین فیلم‌برداری", "📺" to "تلویزیون", "🔋" to "باتری",
        "🔌" to "دوشاخه برق", "💡" to "لامپ ایده", "🔦" to "چراغ‌قوه",
        "📖" to "کتاب باز", "📚" to "کتاب‌ها", "📝" to "یادداشت", "✏" to "مداد",
        "✒" to "خودنویس", "📌" to "پین", "📍" to "مکان", "📎" to "گیره",
        "📁" to "پوشه", "📂" to "پوشه باز", "📄" to "سند", "📅" to "تقویم",
        "⏰" to "ساعت زنگ‌دار", "⏱" to "کرنومتر", "⏳" to "ساعت شنی",
        "🔒" to "قفل بسته", "🔓" to "قفل باز", "🔑" to "کلید", "⚙" to "تنظیمات",
        "🔧" to "آچار", "🔨" to "چکش", "🛠" to "ابزار", "🔎" to "ذره بین", "🔍" to "جستجو",
        "✉" to "نامه", "📩" to "پیام ورودی", "📤" to "ارسال", "📥" to "دریافت",
        "📦" to "بسته", "🗑" to "سطل زباله", "🚀" to "موشک", "✈" to "هواپیما",
        "🚗" to "خودرو", "🚕" to "تاکسی", "🏠" to "خانه", "🏢" to "ساختمان",
        "💰" to "کیسه پول", "💵" to "اسکناس", "💳" to "کارت بانکی", "🛒" to "سبد خرید",
        "☕" to "قهوه", "🍵" to "چای", "🍕" to "پیتزا", "🍔" to "همبرگر", "🎂" to "کیک تولد",
        "✅" to "تیک سبز", "✔" to "تیک", "☑" to "تیک خورده", "❌" to "ضربدر قرمز",
        "✖" to "ضربدر", "❎" to "ضربدر سبز", "⚠" to "هشدار", "⛔" to "ورود ممنوع",
        "🚫" to "ممنوع", "❗" to "علامت تعجب قرمز", "❓" to "علامت سوال قرمز",
        "⁉" to "سوال و تعجب", "‼" to "تعجب دوتایی", "💯" to "صد درصد",
        "➕" to "به علاوه", "➖" to "منها", "➗" to "تقسیم", "➡" to "فلش راست",
        "⬅" to "فلش چپ", "⬆" to "فلش بالا", "⬇" to "فلش پایین", "🔄" to "تازه‌سازی",
        "▶" to "پخش", "⏸" to "مکث", "⏹" to "توقف", "◀" to "قبلی",
        "🔴" to "دایره قرمز", "🟠" to "دایره نارنجی", "🟡" to "دایره زرد",
        "🟢" to "دایره سبز", "🔵" to "دایره آبی", "🟣" to "دایره بنفش",
        "⚫" to "دایره مشکی", "⚪" to "دایره سفید", "▪" to "مربع کوچک", "▫" to "مربع سفید",
        "🔹" to "لوزی آبی", "🔸" to "لوزی نارنجی", "🚩" to "پرچم قرمز", "🇮🇷" to "پرچم ایران"
    )

    private fun isSkinTone(cp: Int): Boolean = cp in 0x1F3FB..0x1F3FF
    private fun isRegionalIndicator(cp: Int): Boolean = cp in 0x1F1E6..0x1F1FF
    private fun isIgnorableMod(cp: Int): Boolean = cp == 0xFE0F || cp == 0xFE0E || isSkinTone(cp)
    private fun isTagChar(cp: Int): Boolean = cp in 0xE0020..0xE007F

    @Volatile private var firstCpSet: Set<Int> = buildFirstCpSet(map)
    @Volatile private var maxKeyLen: Int = 8

    private fun buildFirstCpSet(m: Map<String, String>): HashSet<Int> {
        val s = HashSet<Int>(m.size)
        for (k in m.keys) {
            if (k.isNotEmpty()) s.add(k.codePointAt(0))
        }
        return s
    }

    fun replaceEmojis(text: String): String {
        val curMap = map
        val starters = firstCpSet
        var hasCandidate = false
        var idx = 0
        while (idx < text.length) {
            val cp = text.codePointAt(idx)
            if (cp >= 0x1F000 || cp in 0x2190..0x2BFF || cp == 0x203C || cp == 0x2049 ||
                cp == 0x20E3 || cp == 0xFE0F || cp == 0x00A9 || cp == 0x00AE
            ) {
                hasCandidate = true
                break
            }
            idx += Character.charCount(cp)
        }
        if (!hasCandidate) return text

        val maxLen = maxKeyLen
        val sb = StringBuilder(text.length + 32)
        val keyBuf = StringBuilder(16)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val step = Character.charCount(cp)

            if (isIgnorableMod(cp) || cp == 0x20E3) {
                i += step
                continue
            }

            if (cp in starters) {
                keyBuf.setLength(0)
                keyBuf.appendCodePoint(cp)
                var j = i + step
                var bestLabel: String? = curMap[keyBuf.toString()]
                var bestEnd = if (bestLabel != null) j else -1
                var afterZwj = false
                val startRegional = isRegionalIndicator(cp)

                while (j < text.length && keyBuf.length < maxLen) {
                    val ncp = text.codePointAt(j)
                    val nStep = Character.charCount(ncp)
                    if (isIgnorableMod(ncp)) {
                        j += nStep
                        if (bestLabel != null && !afterZwj && bestEnd == j - nStep) {
                            bestEnd = j
                        }
                        continue
                    }
                    val canContinue = when {
                        afterZwj -> true
                        ncp == 0x200D -> true
                        ncp == 0x20E3 -> true
                        startRegional && isRegionalIndicator(ncp) -> true
                        isTagChar(ncp) -> true
                        else -> false
                    }
                    if (!canContinue) break

                    keyBuf.appendCodePoint(ncp)
                    j += nStep
                    afterZwj = (ncp == 0x200D)

                    if (!afterZwj) {
                        val hit = curMap[keyBuf.toString()]
                        if (hit != null) {
                            bestLabel = hit
                            bestEnd = j
                        }
                    }
                }

                if (bestLabel != null && bestEnd > i) {
                    sb.append(' ').append(bestLabel).append(' ')
                    i = bestEnd
                    while (i < text.length) {
                        val tcp = text.codePointAt(i)
                        if (isIgnorableMod(tcp)) i += Character.charCount(tcp) else break
                    }
                    continue
                }
            }

            sb.append(text, i, i + step)
            i += step
        }
        return sb.toString()
    }

    @Volatile private var assetsLoaded = false
    private val loadLock = Any()

    fun loadFromAssets(ctx: android.content.Context) {
        if (assetsLoaded) return
        synchronized(loadLock) {
            if (assetsLoaded) return
            try {
                val merged = HashMap<String, String>(2600)
                ctx.applicationContext.assets.open("fa_emoji.tsv").use { stream ->
                    java.io.BufferedReader(java.io.InputStreamReader(stream, Charsets.UTF_8)).use { br ->
                        br.forEachLine { line ->
                            val tab = line.indexOf('\t')
                            if (tab > 0 && tab + 1 < line.length) {
                                val k = line.substring(0, tab).replace("\uFE0F", "").replace("\uFE0E", "").trim()
                                val v = line.substring(tab + 1).trim()
                                if (k.isNotEmpty() && v.isNotEmpty()) merged[k] = v
                            }
                        }
                    }
                }
                merged.putAll(map)
                var maxL = 8
                for (k in merged.keys) if (k.length > maxL) maxL = k.length
                maxKeyLen = maxL.coerceAtMost(28)
                firstCpSet = buildFirstCpSet(merged)
                map = merged
                assetsLoaded = true
            } catch (_: Exception) {
                assetsLoaded = true
            }
        }
    }
}
