package com.ganji.tts

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ContentValues
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private data class VoiceEntry(
        val kind: String, // "fa_piper" | "fa_cilla" | "en_piper"
        val id: String,
        val label: String,
        val voiceKey: String,
        val isBuiltIn: Boolean,
        val isActive: Boolean
    )

    private val executor = Executors.newSingleThreadExecutor()
    @Volatile private var stopRequested = false
    private val playGeneration = java.util.concurrent.atomic.AtomicLong(0L)
    @Volatile private var activeTrack: AudioTrack? = null

    private val REQ_EXPORT_DICT = 1001
    private val REQ_IMPORT_DICT = 1002
    private val REQ_IMPORT_FA_VOICE = 1003
    private val REQ_IMPORT_EN_VOICE = 1004

    private lateinit var inputText: EditText
    private lateinit var statusBadge: TextView
    private lateinit var faVoicesContainer: LinearLayout
    private lateinit var enVoicesContainer: LinearLayout
    private lateinit var btnDeleteCilla: Button
    private lateinit var readingSummaryText: TextView
    private lateinit var dictSummaryText: TextView

    private var refreshDictUi: (() -> Unit)? = null

    // پالت مدرن و پرکنتراست (WCAG AAA)
    private val cBg = Color.parseColor("#F3F6FA")
    private val cCard = Color.WHITE
    private val cBorder = Color.parseColor("#DDE4EE")
    private val cPrimary = Color.parseColor("#1D5B9B")
    private val cPrimarySoft = Color.parseColor("#E8F1FB")
    private val cTextMain = Color.parseColor("#141E2B")
    private val cTextSub = Color.parseColor("#4B5B70")
    private val cDanger = Color.parseColor("#C62828")
    private val cDangerSoft = Color.parseColor("#FDECEC")
    private val cSuccess = Color.parseColor("#1B7A43")
    private val cSuccessSoft = Color.parseColor("#E8F6EE")

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()

    private fun roundedBg(fill: Int, radiusDp: Int, strokeColor: Int = Color.TRANSPARENT, strokeDp: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeDp > 0) setStroke(dp(strokeDp), strokeColor)
        }

    private fun topRoundedBg(fill: Int, radiusDp: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            val r = dp(radiusDp).toFloat()
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }

    private fun makeCard(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundedBg(cCard, 16, cBorder, 1)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) }
    }

    private fun makeSectionTitle(title: String, subtitle: String? = null): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(8))
            addView(TextView(this@MainActivity).apply {
                text = title
                textSize = 15.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(cTextMain)
            })
            if (!subtitle.isNullOrBlank()) {
                addView(TextView(this@MainActivity).apply {
                    text = subtitle
                    textSize = 12.5f
                    setTextColor(cTextSub)
                    setPadding(0, dp(2), 0, 0)
                })
            }
        }

    private fun makeButton(
        label: String,
        bgColor: Int,
        textColor: Int,
        strokeColor: Int = Color.TRANSPARENT,
        heightDp: Int = 48
    ): Button = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 14f
        setTextColor(textColor)
        setTypeface(null, Typeface.BOLD)
        minimumHeight = dp(heightDp)
        background = roundedBg(bgColor, 12, strokeColor, if (strokeColor != Color.TRANSPARENT) 1 else 0)
        setPadding(dp(14), dp(8), dp(14), dp(8))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = cBg
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        }

        val root = ScrollView(this).apply {
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            fitsSystemWindows = true
            setBackgroundColor(cBg)
        }
        val mainCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(24))
        }

        // 1) هدر تمیز و مدرن
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(14))
        }
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(TextView(this).apply {
            text = "راوی‌یار"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(cTextMain)
        })
        titleRow.addView(TextView(this).apply {
            text = "نسخه ۲.۱.۰"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(cPrimary)
            background = roundedBg(cPrimarySoft, 20)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(10) }
        })
        header.addView(titleRow)

        statusBadge = TextView(this).apply {
            text = "در حال آماده‌سازی موتور گفتار..."
            textSize = 13f
            setTextColor(cTextSub)
            setPadding(0, dp(6), 0, 0)
        }
        header.addView(statusBadge)
        mainCol.addView(header)

        // 2) کارت تست و خوانش سریع
        val testCard = makeCard()
        testCard.addView(makeSectionTitle("آزمایش سریع صدا"))

        val defaultSample = "سلام! به نسخه‌ی جدید راوی‌یار خوش آمدید. آیا لحن سوالی و تعجبی در این نسخه طبیعی‌تر شده است؟"
        val sharedText = if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }
        } else null

        inputText = EditText(this).apply {
            setText(sharedText ?: defaultSample)
            hint = "متن فارسی یا دوزبانه را اینجا بنویسید..."
            minLines = 3
            maxLines = 6
            textSize = 14.5f
            setTextColor(cTextMain)
            setHintTextColor(cTextSub)
            gravity = Gravity.TOP or Gravity.START
            background = roundedBg(cBg, 12, cBorder, 1)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            contentDescription = "کادر متن برای آزمایش خوانش"
        }
        testCard.addView(inputText)

        // چیپ‌های متن نمونه (فشرده و دسترس‌پذیر)
        val presets = listOf(
            "سوالی و تعجبی" to "نه بابا! جدی می‌گی؟ پس چرا دیشب بهم نگفتی؟ واقعاً دستت درد نکنه!",
            "دوزبانه" to "نسخه‌ی جدید Ravyar با فرمت PDF و فایل APK روی Android کاملاً آفلاین کار می‌کند.",
            "ایموجی و عدد" to "امروز ساعت 14:30 دمای هوا 24 درجه است ☀️ فایل با موفقیت ذخیره شد ✅"
        )
        val presetRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, dp(8))
        }
        for ((lbl, sample) in presets) {
            val chip = Button(this).apply {
                text = lbl
                isAllCaps = false
                textSize = 12f
                setTextColor(cPrimary)
                minimumHeight = dp(38)
                background = roundedBg(cPrimarySoft, 20)
                setPadding(dp(10), dp(4), dp(10), dp(4))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(dp(3), 0, dp(3), 0)
                }
                setOnClickListener { inputText.setText(sample) }
            }
            presetRow.addView(chip)
        }
        testCard.addView(presetRow)

        val playRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(2), 0, 0)
        }
        val btnPlay = makeButton("▶ پخش", cPrimary, Color.WHITE).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f).apply { marginEnd = dp(6) }
            setOnClickListener { speakText(inputText.text.toString().trim()) }
        }
        val btnStop = makeButton("⏹ توقف", cBg, cTextMain, cBorder).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.9f).apply { marginEnd = dp(6) }
            setOnClickListener { stopPlayback() }
        }
        val btnSave = makeButton("💾 WAV", cBg, cPrimary, cBorder).apply {
            contentDescription = "ذخیره خروجی به صورت فایل صوتی ویو"
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.9f)
            setOnClickListener { saveWav(inputText.text.toString().trim()) }
        }
        playRow.addView(btnPlay); playRow.addView(btnStop); playRow.addView(btnSave)
        testCard.addView(playRow)
        mainCol.addView(testCard)

        // 3) کارت صداها (خلوت: اسلایدرهای سرعت و پیچ هر صدا با کلیک روی خود صدا باز می‌شود)
        val voicesCard = makeCard()
        voicesCard.addView(makeSectionTitle(
            "صداها و تنظیمات اختصاصی هر مدل",
            "روی هر صدا بزنید تا فعال‌سازی، سرعت و پیچ همان صدا را تنظیم کنید."
        ))

        voicesCard.addView(TextView(this).apply {
            text = "صداهای فارسی"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(cPrimary)
            setPadding(0, dp(4), 0, dp(6))
        })
        faVoicesContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        voicesCard.addView(faVoicesContainer)

        val btnAddFa = makeButton("+ افزودن صدای فارسی جدید (Piper / Cilla-Mini)", cPrimarySoft, cPrimary, heightDp = 44).apply {
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
            setOnClickListener {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
                }, REQ_IMPORT_FA_VOICE)
            }
        }
        voicesCard.addView(btnAddFa)

        btnDeleteCilla = makeButton("🗑 حذف بسته‌ی Cilla-Mini", cDangerSoft, cDanger, heightDp = 42).apply {
            textSize = 12.5f
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("حذف بسته Cilla-Mini")
                    .setMessage("بسته صوتی Cilla-Mini حذف و موتور فارسی به لدا بازگردد؟")
                    .setPositiveButton("حذف") { _, _ ->
                        stopPlayback()
                        CillaStore.deleteModel(applicationContext)
                        RavyarPrefs.setActiveFaEngine(applicationContext, "piper")
                        refreshVoicesUI(); updateStatusHeader()
                        Toast.makeText(this@MainActivity, "✅ Cilla-Mini حذف شد", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("انصراف", null).show()
            }
        }
        voicesCard.addView(btnDeleteCilla)

        // جداکننده
        voicesCard.addView(View(this).apply {
            setBackgroundColor(cBorder)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                topMargin = dp(14); bottomMargin = dp(12)
            }
        })

        voicesCard.addView(TextView(this).apply {
            text = "صداهای انگلیسی"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(cPrimary)
            setPadding(0, 0, 0, dp(6))
        })
        enVoicesContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        voicesCard.addView(enVoicesContainer)

        val btnAddEn = makeButton("+ افزودن صدای انگلیسی جدید (Piper)", cBg, cTextMain, cBorder, heightDp = 44).apply {
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
            setOnClickListener {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
                }, REQ_IMPORT_EN_VOICE)
            }
        }
        voicesCard.addView(btnAddEn)
        mainCol.addView(voicesCard)

        // 4) کارت تنظیمات، ابزارها و کانال پروژه
        val toolsCard = makeCard()
        toolsCard.addView(makeSectionTitle("تنظیمات و امکانات"))

        val (readingRow, readingSub) = makeActionRow("🎛️ تنظیمات خوانش", "") { showReadingSettingsDialog() }
        readingSummaryText = readingSub
        toolsCard.addView(readingRow)

        val (dictRow, dictSub) = makeActionRow("📖 دیکشنری تلفظ شخصی", "") { showDictionaryDialog() }
        dictSummaryText = dictSub
        toolsCard.addView(dictRow)

        val (sysTtsRow, _) = makeActionRow(
            "⚙️ تنظیمات تبدیل متن به گفتار سیستم",
            "انتخاب راوی‌یار به‌عنوان موتور گفتار پیش‌فرض گوشی"
        ) {
            try {
                startActivity(Intent("com.android.settings.TTS_SETTINGS"))
            } catch (_: Throwable) {
                Toast.makeText(this, "از تنظیمات گوشی بخش Text-to-speech را باز کنید", Toast.LENGTH_LONG).show()
            }
        }
        toolsCard.addView(sysTtsRow)

        val (channelRow, _) = makeActionRow(
            "📢 عضویت در کانال پروژه جهت آگاهی از به‌روزرسانی‌های جدید",
            "@RavyarTTS — دریافت نسخه‌های جدید، مدل‌های صدا و راهنما",
            highlight = true
        ) { openProjectChannel() }
        toolsCard.addView(channelRow)

        mainCol.addView(toolsCard)
        root.addView(mainCol)
        setContentView(root)

        refreshVoicesUI()
        refreshSummaries()
        updateStatusHeader()

        // آماده‌سازی در پس‌زمینه
        executor.execute {
            try {
                TtsEngine.ensureInitialized(applicationContext)
                if (RavyarPrefs.isAutoSwitchEn(applicationContext)) {
                    EnglishEngine.preloadAsync(applicationContext)
                }
                if (RavyarPrefs.getActiveFaEngine(applicationContext) == "cilla" && CillaStore.isReady(applicationContext)) {
                    CillaStore.preloadAsync(applicationContext)
                }
                runOnUiThread { updateStatusHeader() }
            } catch (e: Exception) {
                runOnUiThread { statusBadge.text = "خطا در آماده‌سازی موتور: ${e.message}" }
            }
        }

        // دعوت یک‌باره به کانال پروژه
        maybeShowChannelPromptOnce()
    }

    private fun makeActionRow(
        title: String,
        subtitle: String,
        highlight: Boolean = false,
        onClick: () -> Unit
    ): Pair<LinearLayout, TextView> {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            isFocusable = true
            minimumHeight = dp(54)
            background = roundedBg(
                if (highlight) cPrimarySoft else cBg,
                12,
                if (highlight) cPrimary else cBorder,
                1
            )
            setPadding(dp(14), dp(11), dp(14), dp(11))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
            setOnClickListener { onClick() }
        }
        row.addView(TextView(this).apply {
            text = title
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(if (highlight) cPrimary else cTextMain)
        })
        val subTv = TextView(this).apply {
            text = subtitle
            textSize = 12f
            setTextColor(cTextSub)
            setPadding(0, dp(3), 0, 0)
        }
        row.addView(subTv)
        return row to subTv
    }

    private fun refreshSummaries() {
        val pTitle = RavyarPrefs.punctuationLevelTitle(RavyarPrefs.getPunctuationLevel(this))
        val emojiState = if (RavyarPrefs.isReadEmojis(this)) "ایموجی: فعال" else "ایموجی: خاموش"
        val enState = if (RavyarPrefs.isAutoSwitchEn(this)) "انگلیسی خودکار: روشن" else "انگلیسی خودکار: خاموش"
        readingSummaryText.text = "علائم: $pTitle  •  $emojiState  •  $enState"
        val dictCount = CustomDictionary.getAll(this).size
        dictSummaryText.text = "$dictCount واژه ثبت‌شده (پشتیبان‌گیری و افزودن تلفظ دلخواه)"
    }

    private fun updateStatusHeader() {
        val faName = VoiceManager.getActivePersianDisplayName(this)
        val enName = VoiceManager.getActiveEnglishVoiceName(this)
        statusBadge.text = "صدای فعال فارسی: $faName  •  انگلیسی: $enName"
    }

    private fun refreshVoicesUI() {
        faVoicesContainer.removeAllViews()
        enVoicesContainer.removeAllViews()

        val activeEng = RavyarPrefs.getActiveFaEngine(this)
        val activeFaId = VoiceManager.getActiveVoiceId(this)
        val cillaReady = CillaStore.isReady(this)
        val activeSpk = RavyarPrefs.getCillaSpeaker(this)

        for (v in VoiceManager.listVoices(this)) {
            val label = if (v.isBuiltIn) "لدا (دوزبانه‌ی پیش‌فرض)" else v.name
            val entry = VoiceEntry(
                kind = "fa_piper",
                id = v.id,
                label = label,
                voiceKey = RavyarPrefs.faPiperKey(v.id),
                isBuiltIn = v.isBuiltIn,
                isActive = (activeEng == "piper" && v.id == activeFaId)
            )
            faVoicesContainer.addView(makeVoiceRowView(entry))
        }

        if (cillaReady) {
            for (spk in CillaStore.installedSpeakers(this)) {
                val entry = VoiceEntry(
                    kind = "fa_cilla",
                    id = spk,
                    label = "Cilla-Mini — ${CillaStore.speakerDisplayName(spk)}",
                    voiceKey = RavyarPrefs.faCillaKey(spk),
                    isBuiltIn = true,
                    isActive = (activeEng == "cilla" && spk == activeSpk)
                )
                faVoicesContainer.addView(makeVoiceRowView(entry))
            }
            btnDeleteCilla.visibility = View.VISIBLE
        } else {
            btnDeleteCilla.visibility = View.GONE
        }

        val activeEnId = VoiceManager.getActiveEnglishVoiceId(this)
        for (v in VoiceManager.listEnglishVoices(this)) {
            val entry = VoiceEntry(
                kind = "en_piper",
                id = v.id,
                label = v.name,
                voiceKey = RavyarPrefs.enPiperKey(v.id),
                isBuiltIn = v.isBuiltIn,
                isActive = (v.id == activeEnId)
            )
            enVoicesContainer.addView(makeVoiceRowView(entry))
        }
    }

    private fun makeVoiceRowView(entry: VoiceEntry): LinearLayout {
        val spdPct = (RavyarPrefs.getVoiceSpeed(this, entry.voiceKey) * 100f).roundToInt()
        val pitchPct = (RavyarPrefs.getVoicePitch(this, entry.voiceKey) * 100f).roundToInt()

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            minimumHeight = dp(56)
            background = roundedBg(
                if (entry.isActive) cPrimarySoft else cBg,
                12,
                if (entry.isActive) cPrimary else cBorder,
                1
            )
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(7) }
            val stateDesc = if (entry.isActive) "فعال" else "غیرفعال"
            val isIntegratedEn = (entry.kind == "en_piper" && entry.id == VoiceManager.BUILTIN_EN_ID)
            contentDescription = if (isIntegratedEn) {
                "${entry.label}، $stateDesc. انگلیسی به‌صورت یکپارچه توسط صدای دوزبانه خوانده می‌شود."
            } else {
                "${entry.label}، $stateDesc، سرعت $spdPct درصد، پیچ $pitchPct درصد. برای باز کردن تنظیمات بزنید."
            }
            setOnClickListener { showVoiceSettingsSheet(entry) }
        }

        val infoCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        infoCol.addView(TextView(this).apply {
            text = (if (entry.isActive) "✅ " else "🎙️ ") + entry.label
            textSize = 14f
            setTypeface(null, if (entry.isActive) Typeface.BOLD else Typeface.NORMAL)
            setTextColor(if (entry.isActive) cPrimary else cTextMain)
        })
        val isIntegratedEnRow = (entry.kind == "en_piper" && entry.id == VoiceManager.BUILTIN_EN_ID)
        infoCol.addView(TextView(this).apply {
            text = if (isIntegratedEnRow) {
                "هماهنگ با لدا • بدون مصرف رم اضافه"
            } else {
                "سرعت: $spdPct٪  •  پیچ: $pitchPct٪"
            }
            textSize = 12f
            setTextColor(cTextSub)
            setPadding(0, dp(2), 0, 0)
        })
        row.addView(infoCol)

        row.addView(TextView(this).apply {
            text = "تنظیمات ⚙"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(cPrimary)
            background = roundedBg(cCard, 10, cBorder, 1)
            setPadding(dp(10), dp(6), dp(10), dp(6))
        })
        return row
    }

    /**
     * پنجره‌ی کشویی تنظیمات اختصاصی هر صدا (سرعت، پیچ، فعال‌سازی، تست و حذف)
     * برای هر مدل ایمپورت‌شده به‌صورت خودکار و بدون سقف تعداد ساخته می‌شود.
     */
    private fun showVoiceSettingsSheet(entry: VoiceEntry) {
        val dlg = Dialog(this)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val scroll = ScrollView(this).apply {
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = topRoundedBg(cCard, 22)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(22))
        }

        // دستگیره بالای شیت
        box.addView(View(this).apply {
            background = roundedBg(cBorder, 4)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(12)
            }
        })

        box.addView(TextView(this).apply {
            text = entry.label
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setTextColor(cTextMain)
        })
        val isIntegratedEn = (entry.kind == "en_piper" && entry.id == VoiceManager.BUILTIN_EN_ID)
        val isBilingualFa = (entry.kind == "fa_piper" && VoiceManager.isVoiceBilingual(this, entry.id))
        val kindDesc = when {
            entry.kind == "fa_cilla" -> "صدای فارسی • موتور Cilla-Mini"
            isIntegratedEn -> "حالت پیش‌فرض • خوانش یکپارچه‌ی انگلیسی توسط لدا (در صورت تمایل می‌توانید صدای انگلیسی مجزا وارد کنید)"
            entry.kind == "en_piper" -> "صدای انگلیسی مجزا • موتور Piper"
            isBilingualFa -> "صدای دوزبانه (فارسی و انگلیسی) • موتور Piper"
            else -> "صدای فارسی • موتور Piper"
        }
        box.addView(TextView(this).apply {
            text = kindDesc
            textSize = 12.5f
            setTextColor(cTextSub)
            setPadding(0, dp(2), 0, dp(14))
        })

        // دکمه‌ی فعال‌سازی صدا
        val btnActivate = makeButton(
            if (entry.isActive) "✓ این صدا هم‌اکنون فعال است" else "انتخاب به‌عنوان صدای فعال",
            if (entry.isActive) cSuccessSoft else cPrimary,
            if (entry.isActive) cSuccess else Color.WHITE,
            heightDp = 46
        ).apply {
            isEnabled = !entry.isActive
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
            setOnClickListener {
                activateVoiceEntry(entry) {
                    refreshVoicesUI(); updateStatusHeader()
                    dlg.dismiss()
                }
            }
        }
        box.addView(btnActivate)

        // سازنده‌ی اسلایدر دسترس‌پذیر با دکمه‌های + و - (مناسب TalkBack)
        fun addAccessibleSlider(
            title: String,
            minPct: Int,
            maxPct: Int,
            stepPct: Int,
            initialPct: Int,
            onChanged: (Int) -> Unit
        ): (() -> Unit) {
            val steps = (maxPct - minPct) / stepPct
            var curPct = initialPct.coerceIn(minPct, maxPct)

            val lbl = TextView(this).apply {
                textSize = 13.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(cTextMain)
                setPadding(0, dp(6), 0, dp(4))
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, 0, dp(10))
            }
            val bar = SeekBar(this).apply {
                max = steps
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            fun applyPct(newPct: Int, notify: Boolean) {
                curPct = newPct.coerceIn(minPct, maxPct)
                val p = ((curPct - minPct) / stepPct).coerceIn(0, steps)
                if (bar.progress != p) bar.progress = p
                lbl.text = "$title: $curPct٪"
                bar.contentDescription = "$title $curPct درصد"
                if (notify) onChanged(curPct)
            }
            val btnMinus = makeButton("−", cBg, cTextMain, cBorder, heightDp = 42).apply {
                contentDescription = "کاهش $title"
                layoutParams = LinearLayout.LayoutParams(dp(46), dp(42)).apply { marginEnd = dp(6) }
                setOnClickListener { applyPct(curPct - stepPct, true) }
            }
            val btnPlus = makeButton("+", cBg, cTextMain, cBorder, heightDp = 42).apply {
                contentDescription = "افزایش $title"
                layoutParams = LinearLayout.LayoutParams(dp(46), dp(42)).apply { marginStart = dp(6) }
                setOnClickListener { applyPct(curPct + stepPct, true) }
            }
            bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) applyPct(minPct + p * stepPct, true)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
            applyPct(curPct, false)
            box.addView(lbl)
            row.addView(btnMinus); row.addView(bar); row.addView(btnPlus)
            box.addView(row)
            return { applyPct(100, true) }
        }

        var resetSpeed: (() -> Unit) = {}
        var resetPitch: (() -> Unit) = {}
        var resetNoise: (() -> Unit)? = null

        if (isIntegratedEn) {
            box.addView(TextView(this).apply {
                text = "در این حالت، سرعت، پیچ و انعطاف صدای انگلیسی مستقیماً از تنظیمات صدای دوزبانه‌ی لدا پیروی می‌کند."
                textSize = 13f
                setTextColor(cTextSub)
                setPadding(0, dp(4), 0, dp(10))
            })
        } else {
            val initSpd = (RavyarPrefs.getVoiceSpeed(this, entry.voiceKey) * 100f).roundToInt()
            resetSpeed = addAccessibleSlider("سرعت خوانش این صدا", 50, 250, 5, initSpd) { pct ->
                RavyarPrefs.setVoiceSpeed(this, entry.voiceKey, pct / 100f)
                refreshVoicesUI()
            }

            val initPitch = (RavyarPrefs.getVoicePitch(this, entry.voiceKey) * 100f).roundToInt()
            resetPitch = addAccessibleSlider("پیچ (زیر و بمی) این صدا", 60, 160, 5, initPitch) { pct ->
                RavyarPrefs.setVoicePitch(this, entry.voiceKey, pct / 100f)
                refreshVoicesUI()
            }

            // اسلایدر دسترس‌پذیر انعطاف و تنوع لحن برای مدل‌های فارسی/دوزبانه Piper (قابل تغییر توسط کاربر)
            if (entry.kind == "fa_piper") {
                val defNoise = if (entry.id == VoiceManager.BUILTIN_ID || isBilingualFa) 0.600f else 0.50f
                val defNoisePct = (defNoise * 100f).roundToInt()
                var curNoisePct = (RavyarPrefs.getVoiceNoiseScale(this, entry.voiceKey, defNoise) * 100f).roundToInt().coerceIn(20, 85)

                val lblN = TextView(this).apply {
                    textSize = 13.5f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(cTextMain)
                    setPadding(0, dp(6), 0, dp(4))
                }
                val rowN = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, 0, 0, dp(10))
                }
                val barN = SeekBar(this).apply {
                    max = 65 // 0.20 .. 0.85
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                fun applyNoise(newPct: Int, notify: Boolean) {
                    curNoisePct = newPct.coerceIn(20, 85)
                    val p = curNoisePct - 20
                    if (barN.progress != p) barN.progress = p
                    val v = curNoisePct / 100f
                    lblN.text = String.format(Locale.US, "انعطاف و تنوع لحن (پیش‌فرض %.2f): %.2f", defNoise, v)
                    barN.contentDescription = String.format(Locale.US, "انعطاف صدا %.2f", v)
                    if (notify) RavyarPrefs.setVoiceNoiseScale(this@MainActivity, entry.voiceKey, v)
                }
                val btnNMinus = makeButton("−", cBg, cTextMain, cBorder, heightDp = 42).apply {
                    contentDescription = "کاهش انعطاف صدا"
                    layoutParams = LinearLayout.LayoutParams(dp(46), dp(42)).apply { marginEnd = dp(6) }
                    setOnClickListener { applyNoise(curNoisePct - 5, true) }
                }
                val btnNPlus = makeButton("+", cBg, cTextMain, cBorder, heightDp = 42).apply {
                    contentDescription = "افزایش انعطاف صدا"
                    layoutParams = LinearLayout.LayoutParams(dp(46), dp(42)).apply { marginStart = dp(6) }
                    setOnClickListener { applyNoise(curNoisePct + 5, true) }
                }
                barN.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                        if (fromUser) applyNoise(20 + p, true)
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) {}
                    override fun onStopTrackingTouch(sb: SeekBar?) {}
                })
                applyNoise(curNoisePct, false)
                box.addView(lblN)
                rowN.addView(btnNMinus); rowN.addView(barN); rowN.addView(btnNPlus)
                box.addView(rowN)
                resetNoise = {
                    applyNoise(defNoisePct, false)
                    RavyarPrefs.setVoiceNoiseScale(this@MainActivity, entry.voiceKey, defNoise)
                }
            }
        }

        // ردیف تست سریع و بازنشانی
        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(14), 0, dp(4))
        }
        val btnTest = makeButton("▶ تست همین صدا", cPrimarySoft, cPrimary, heightDp = 44).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f).apply { marginEnd = dp(6) }
            setOnClickListener {
                activateVoiceEntry(entry) {
                    refreshVoicesUI(); updateStatusHeader()
                    val sample = when {
                        entry.kind == "en_piper" ->
                            "Hello! Testing speed and clarity for this English voice."
                        isBilingualFa ->
                            "سلام! صدای من لداست. سرعت، انعطاف لحن و خوانش کلمات انگلیسی مثل Settings و Bluetooth را می‌توانید همین الان بشنوید."
                        else ->
                            "سلام! این یک نمونه‌ی کوتاه برای تست سرعت و پیچ این صدا است."
                    }
                    speakText(sample, forceLang = if (entry.kind == "en_piper") "en" else "fa")
                }
            }
        }
        val btnReset = makeButton("↺ بازنشانی", cBg, cTextMain, cBorder, heightDp = 44).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.9f)
            setOnClickListener {
                resetSpeed(); resetPitch(); resetNoise?.invoke()
                Toast.makeText(this@MainActivity, "تنظیمات این صدا به پیش‌فرض برگشت", Toast.LENGTH_SHORT).show()
            }
        }
        actionRow.addView(btnTest); actionRow.addView(btnReset)
        box.addView(actionRow)

        if (!entry.isBuiltIn) {
            val btnDel = makeButton("🗑 حذف این صدا", cDangerSoft, cDanger, heightDp = 44).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
                setOnClickListener {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("حذف صدا")
                        .setMessage("آیا مطمئن هستید صدا «${entry.label}» حذف شود؟")
                        .setPositiveButton("حذف") { _, _ ->
                            stopPlayback()
                            dlg.dismiss()
                            val appCtx = applicationContext
                            RavyarPrefs.deleteVoiceParams(appCtx, entry.voiceKey)
                            executor.execute {
                                if (entry.kind == "en_piper") {
                                    val wasActive = VoiceManager.getActiveEnglishVoiceId(appCtx) == entry.id
                                    if (wasActive) {
                                        VoiceManager.setActiveEnglishVoice(appCtx, VoiceManager.BUILTIN_EN_ID)
                                        try { EnglishEngine.switchVoice(appCtx, VoiceManager.BUILTIN_EN_ID) } catch (_: Exception) {}
                                    }
                                    VoiceManager.deleteEnglishVoice(appCtx, entry.id)
                                } else {
                                    val wasActive = VoiceManager.getActiveVoiceId(appCtx) == entry.id
                                    if (wasActive) {
                                        VoiceManager.setActiveVoice(appCtx, VoiceManager.BUILTIN_ID)
                                        try { TtsEngine.switchVoice(appCtx, VoiceManager.BUILTIN_ID) } catch (_: Exception) {}
                                    }
                                    VoiceManager.deleteVoice(appCtx, entry.id)
                                }
                                runOnUiThread {
                                    if (!isFinishing && !isDestroyed) {
                                        refreshVoicesUI(); updateStatusHeader()
                                    }
                                }
                            }
                        }
                        .setNegativeButton("انصراف", null).show()
                }
            }
            box.addView(btnDel)
        }

        val btnClose = makeButton("بستن", cBg, cTextSub, cBorder, heightDp = 42).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
            setOnClickListener { dlg.dismiss() }
        }
        box.addView(btnClose)

        scroll.addView(box)
        dlg.setContentView(scroll)
        dlg.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dlg.show()
    }

    private fun activateVoiceEntry(entry: VoiceEntry, onReady: () -> Unit) {
        stopPlayback()
        when (entry.kind) {
            "fa_piper" -> {
                RavyarPrefs.setActiveFaEngine(this, "piper")
                VoiceManager.setActiveVoice(this, entry.id)
                executor.execute {
                    try {
                        TtsEngine.switchVoice(applicationContext, entry.id)
                        runOnUiThread { onReady() }
                    } catch (e: Exception) {
                        runOnUiThread { Toast.makeText(this, "خطا در تغییر صدا: ${e.message}", Toast.LENGTH_LONG).show() }
                    }
                }
            }
            "fa_cilla" -> {
                RavyarPrefs.setActiveFaEngine(this, "cilla")
                RavyarPrefs.setCillaSpeaker(this, entry.id)
                CillaStore.preloadAsync(applicationContext)
                onReady()
            }
            "en_piper" -> {
                VoiceManager.setActiveEnglishVoice(this, entry.id)
                executor.execute {
                    try {
                        EnglishEngine.switchVoice(applicationContext, entry.id)
                        runOnUiThread { onReady() }
                    } catch (e: Exception) {
                        runOnUiThread { Toast.makeText(this, "خطا در صدای انگلیسی: ${e.message}", Toast.LENGTH_LONG).show() }
                    }
                }
            }
        }
    }

    /**
     * پنجره‌ی تنظیمات خوانش: سطح خوانش علائم و نمادها + دیکشنری ایموجی + انگلیسی خودکار + یکدست‌سازی بلندی صدا
     */
    private fun showReadingSettingsDialog() {
        val scroll = ScrollView(this).apply { layoutDirection = View.LAYOUT_DIRECTION_RTL }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(10))
        }

        box.addView(TextView(this).apply {
            text = "سطح خوانش علائم نگارشی و نمادها"
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(cTextMain)
            setPadding(0, 0, 0, dp(6))
        })

        val rg = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val options = listOf(
            RavyarPrefs.PUNCT_NONE to "حداقل / طبیعی (پیش‌فرض) — فقط با لحن و مکث، بدون نام علائم",
            RavyarPrefs.PUNCT_SYMBOLS to "نمادهای مهم — خواندن @، #، $، %، &، *، +، =، / و...",
            RavyarPrefs.PUNCT_MEDIUM to "متوسط — نمادهای مهم + پرانتز، کروشه، گیومه، خط تیره و دونقطه",
            RavyarPrefs.PUNCT_ALL to "همه‌ی علائم — خواندن نام نقطه، ویرگول، سوال و تعجب (ویرایش متن)"
        )
        val curLevel = RavyarPrefs.getPunctuationLevel(this)
        for ((lvl, desc) in options) {
            val rb = RadioButton(this).apply {
                id = 5000 + lvl
                text = desc
                textSize = 13.5f
                setTextColor(cTextMain)
                setPadding(dp(6), dp(8), dp(6), dp(8))
                isChecked = (lvl == curLevel)
            }
            rg.addView(rb)
        }
        rg.setOnCheckedChangeListener { _, checkedId ->
            val lvl = checkedId - 5000
            if (lvl in RavyarPrefs.PUNCT_NONE..RavyarPrefs.PUNCT_ALL) {
                RavyarPrefs.setPunctuationLevel(this, lvl)
                refreshSummaries()
            }
        }
        box.addView(rg)

        box.addView(View(this).apply {
            setBackgroundColor(cBorder)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                topMargin = dp(10); bottomMargin = dp(10)
            }
        })

        fun addToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
            val sw = Switch(this).apply {
                text = label
                textSize = 14f
                setTextColor(cTextMain)
                isChecked = checked
                minimumHeight = dp(48)
                setPadding(0, dp(6), 0, dp(6))
                setOnCheckedChangeListener { _, isCh ->
                    onChange(isCh)
                    refreshSummaries()
                }
            }
            box.addView(sw)
        }

        addToggle("خواندن ایموجی‌ها به فارسی (دیکشنری داخلی)", RavyarPrefs.isReadEmojis(this)) {
            RavyarPrefs.setReadEmojis(this, it)
        }
        addToggle("تشخیص خودکار زبان انگلیسی در متن دوزبانه", RavyarPrefs.isAutoSwitchEn(this)) {
            RavyarPrefs.setAutoSwitchEn(this, it)
            if (it) EnglishEngine.preloadAsync(applicationContext)
        }
        addToggle("یکدست‌سازی خودکار بلندی صدای فارسی و انگلیسی", RavyarPrefs.isLoudnessMatch(this)) {
            RavyarPrefs.setLoudnessMatch(this, it)
        }

        scroll.addView(box)
        AlertDialog.Builder(this)
            .setTitle("تنظیمات خوانش")
            .setView(scroll)
            .setPositiveButton("بستن", null)
            .show()
    }

    private fun maybeShowChannelPromptOnce() {
        if (RavyarPrefs.hasShownChannelPrompt(this)) return
        RavyarPrefs.setChannelPromptShown(this)
        AlertDialog.Builder(this)
            .setTitle("به کانال راوی‌یار بپیوندید")
            .setMessage("برای اطلاع از نسخه‌های جدید، مدل‌های صوتی تازه و رفع اشکالات، می‌توانید عضو کانال رسمی پروژه (@RavyarTTS) در تلگرام شوید.")
            .setPositiveButton("عضویت در کانال") { _, _ -> openProjectChannel() }
            .setNegativeButton("بعداً", null)
            .show()
    }

    private fun openProjectChannel() {
        val url = RavyarPrefs.CHANNEL_URL
        try {
            val tg = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                setPackage("org.telegram.messenger")
            }
            startActivity(tg)
        } catch (_: Throwable) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (_: Throwable) {
                Toast.makeText(this, "لینک کانال: $url", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showDictionaryDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(18), dp(12), dp(18), dp(8))
        }
        val wordInput = EditText(this).apply { hint = "کلمه اصلی (مثلاً: تست یا Wi-Fi)" }
        val pronInput = EditText(this).apply { hint = "تلفظ دلخواه (مثلاً: تُست یا وای‌فای)" }
        val searchInput = EditText(this).apply { hint = "🔎 جستجو در واژه‌ها..." }
        val countLabel = TextView(this).apply { textSize = 13f; setTextColor(cTextSub) }
        val displayLabels = ArrayList<String>(); val displayKeys = ArrayList<String>()
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, displayLabels)
        val listView = ListView(this).apply {
            this.adapter = adapter
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(220))
        }

        fun refreshList() {
            val all = CustomDictionary.getAll(this); val q = searchInput.text.toString().trim()
            displayLabels.clear(); displayKeys.clear()
            for ((k, v) in all) {
                if (q.isEmpty() || k.contains(q, true) || v.contains(q, true)) {
                    displayKeys.add(k); displayLabels.add("$k  ←  $v")
                }
            }
            countLabel.text = "تعداد واژه‌ها: ${all.size} (نمایش: ${displayLabels.size})"
            adapter.notifyDataSetChanged()
            refreshSummaries()
        }
        refreshDictUi = { refreshList() }
        refreshList()

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { refreshList() }
            override fun afterTextChanged(s: Editable?) {}
        })
        listView.setOnItemClickListener { _, _, pos, _ ->
            val key = displayKeys.getOrNull(pos) ?: return@setOnItemClickListener
            AlertDialog.Builder(this).setTitle("حذف واژه").setMessage("واژه «$key» حذف شود؟")
                .setPositiveButton("حذف") { _, _ -> CustomDictionary.remove(this, key); refreshList() }
                .setNegativeButton("انصراف", null).show()
        }

        val r1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(6), 0, dp(6)) }
        r1.addView(makeButton("➕ افزودن", cPrimary, Color.WHITE, heightDp = 42).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) }
            setOnClickListener {
                val w = wordInput.text.toString().trim(); val p = pronInput.text.toString().trim()
                if (w.isEmpty() || p.isEmpty()) {
                    Toast.makeText(this@MainActivity, "هر دو فیلد را پر کنید", Toast.LENGTH_SHORT).show()
                } else {
                    CustomDictionary.put(this@MainActivity, w, p)
                    wordInput.setText(""); pronInput.setText(""); refreshList()
                }
            }
        })
        r1.addView(makeButton("↺ پیش‌فرض", cBg, cTextMain, cBorder, heightDp = 42).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                CustomDictionary.resetToDefaults(this@MainActivity); refreshList()
            }
        })

        val r2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 0, 0, dp(6)) }
        r2.addView(makeButton("📤 خروجی JSON", cPrimarySoft, cPrimary, heightDp = 40).apply {
            textSize = 12.5f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) }
            setOnClickListener {
                startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE); type = "application/json"
                    putExtra(Intent.EXTRA_TITLE, "ravyar_dictionary.json")
                }, REQ_EXPORT_DICT)
            }
        })
        r2.addView(makeButton("📥 وارد کردن", cPrimarySoft, cPrimary, heightDp = 40).apply {
            textSize = 12.5f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
                }, REQ_IMPORT_DICT)
            }
        })

        box.addView(wordInput); box.addView(pronInput); box.addView(r1); box.addView(r2)
        box.addView(searchInput); box.addView(countLabel); box.addView(listView)

        AlertDialog.Builder(this)
            .setTitle("دیکشنری تلفظ شخصی")
            .setView(box)
            .setPositiveButton("بستن") { _, _ -> refreshDictUi = null }
            .setOnDismissListener { refreshDictUi = null }
            .show()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            REQ_EXPORT_DICT -> Thread {
                try {
                    val json = CustomDictionary.exportToJson(this)
                    contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                    runOnUiThread { Toast.makeText(this, "✅ دیکشنری ذخیره شد", Toast.LENGTH_LONG).show() }
                } catch (e: Exception) {
                    runOnUiThread { Toast.makeText(this, "❌ خطا در ذخیره: ${e.message}", Toast.LENGTH_LONG).show() }
                }
            }.start()

            REQ_IMPORT_DICT -> Thread {
                try {
                    val raw = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        AlertDialog.Builder(this).setTitle("نحوه وارد کردن دیکشنری")
                            .setMessage("واژه‌های فایل جدید با دیکشنری فعلی ادغام شوند یا جایگزین کل دیکشنری گردند؟")
                            .setPositiveButton("ادغام با فعلی") { _, _ -> applyImportedDict(raw, false) }
                            .setNeutralButton("جایگزینی کامل") { _, _ -> applyImportedDict(raw, true) }
                            .setNegativeButton("انصراف", null).show()
                    }
                } catch (e: Exception) {
                    runOnUiThread { Toast.makeText(this, "❌ خطا در خواندن فایل: ${e.message}", Toast.LENGTH_LONG).show() }
                }
            }.start()

            REQ_IMPORT_FA_VOICE -> {
                stopPlayback(); statusBadge.text = "⏳ در حال بررسی و نصب بسته صدای فارسی..."
                executor.execute {
                    val prevEngine = RavyarPrefs.getActiveFaEngine(applicationContext)
                    val prevVoiceId = VoiceManager.getActiveVoiceId(applicationContext)
                    var importedPiper: VoiceItem? = null
                    try {
                        when (val res = VoiceManager.importPersianSmart(applicationContext, uri)) {
                            is PersianImportResult.Cilla -> {
                                CillaStore.preloadAsync(applicationContext)
                                runOnUiThread {
                                    refreshVoicesUI(); updateStatusHeader()
                                    Toast.makeText(this, "✅ بسته Cilla-Mini نصب شد (${res.speakers.size} صدا)", Toast.LENGTH_LONG).show()
                                }
                            }
                            is PersianImportResult.Piper -> {
                                importedPiper = res.item
                                TtsEngine.switchVoice(applicationContext, res.item.id)
                                RavyarPrefs.setActiveFaEngine(applicationContext, "piper")
                                runOnUiThread {
                                    refreshVoicesUI(); updateStatusHeader()
                                    Toast.makeText(this, "✅ صدای «${res.item.name}» اضافه و فعال شد (روی آن بزنید تا سرعت و پیچش را تنظیم کنید)", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    } catch (e: Exception) {
                        importedPiper?.let {
                            VoiceManager.deleteVoice(applicationContext, it.id)
                            RavyarPrefs.setActiveFaEngine(applicationContext, prevEngine)
                            VoiceManager.setActiveVoice(applicationContext, prevVoiceId)
                        }
                        runOnUiThread {
                            refreshVoicesUI(); updateStatusHeader()
                            Toast.makeText(this, "❌ خطا در وارد کردن صدا: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }

            REQ_IMPORT_EN_VOICE -> {
                stopPlayback(); statusBadge.text = "⏳ در حال بررسی و نصب بسته صدای انگلیسی..."
                executor.execute {
                    var imported: VoiceItem? = null
                    try {
                        imported = VoiceManager.importEnglishVoice(applicationContext, uri)
                        VoiceManager.setActiveEnglishVoice(applicationContext, imported.id)
                        EnglishEngine.switchVoice(applicationContext, imported.id)
                        runOnUiThread {
                            refreshVoicesUI(); updateStatusHeader()
                            Toast.makeText(this, "✅ صدای انگلیسی «${imported?.name}» اضافه و فعال شد", Toast.LENGTH_LONG).show()
                        }
                    } catch (e: Exception) {
                        imported?.let { VoiceManager.deleteEnglishVoice(applicationContext, it.id) }
                        runOnUiThread {
                            refreshVoicesUI(); updateStatusHeader()
                            Toast.makeText(this, "❌ خطا در صدای انگلیسی: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        }
    }

    private fun applyImportedDict(raw: String, replaceAll: Boolean) {
        Thread {
            try {
                val (added, updated) = CustomDictionary.importFromText(this, raw, replaceAll)
                runOnUiThread {
                    refreshDictUi?.invoke()
                    refreshSummaries()
                    Toast.makeText(this, "✅ انجام شد: $added واژه جدید، $updated به‌روزرسانی", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "❌ فایل نامعتبر: ${e.message}", Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    private fun stopPlayback() {
        playGeneration.incrementAndGet()
        stopRequested = true
        val t = activeTrack
        try { t?.pause(); t?.flush(); t?.stop() } catch (_: Throwable) {}
    }

    private fun speakText(text: String, forceLang: String = "fa") {
        if (text.isEmpty()) return
        stopPlayback()
        val myGen = playGeneration.incrementAndGet()
        executor.execute {
            if (playGeneration.get() != myGen) return@execute
            stopRequested = false
            val isCancelled: () -> Boolean = { playGeneration.get() != myGen || stopRequested }
            var track: AudioTrack? = null
            try {
                RavyarSynthesizer.synthesize(
                    context = applicationContext,
                    rawText = text,
                    defaultLang = forceLang,
                    baseRate = 1.0f,
                    basePitch = 1.0f,
                    isStopped = isCancelled,
                    onStart = { sr ->
                        if (isCancelled()) return@synthesize false
                        val minBuf = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(8192)
                        val t = AudioTrack.Builder()
                            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sr).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                            .setBufferSizeInBytes(minBuf * 2)
                            .setTransferMode(AudioTrack.MODE_STREAM)
                            .build()
                        if (isCancelled()) {
                            try { t.release() } catch (_: Throwable) {}
                            return@synthesize false
                        }
                        t.play()
                        track = t; activeTrack = t
                        true
                    },
                    onAudioBytes = { bytes, len ->
                        if (isCancelled()) false else { track?.write(bytes, 0, len); !isCancelled() }
                    }
                )
            } catch (e: Exception) {
                if (!isCancelled()) {
                    runOnUiThread { Toast.makeText(this, "خطا در پخش: ${e.message}", Toast.LENGTH_LONG).show() }
                }
            } finally {
                if (activeTrack === track) activeTrack = null
                try { track?.stop(); track?.release() } catch (_: Throwable) {}
            }
        }
    }

    private fun saveWav(text: String) {
        if (text.isEmpty()) return
        Toast.makeText(this, "⏳ در حال ساخت فایل WAV...", Toast.LENGTH_SHORT).show()
        executor.execute {
            try {
                val pcmOut = ByteArrayOutputStream(); var outSr = 22050
                RavyarSynthesizer.synthesize(
                    context = applicationContext,
                    rawText = text,
                    defaultLang = "fa",
                    baseRate = 1.0f,
                    basePitch = 1.0f,
                    isStopped = { false },
                    onStart = { sr -> outSr = sr; true },
                    onAudioBytes = { bytes, len -> pcmOut.write(bytes, 0, len); true }
                )
                val pcmBytes = pcmOut.toByteArray()
                val header = TtsEngine.createWavHeader(pcmBytes.size, outSr)
                val fileName = "ravyar_v210_${System.currentTimeMillis()}.wav"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                        put(MediaStore.Downloads.MIME_TYPE, "audio/wav")
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    }
                    val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
                    contentResolver.openOutputStream(uri)?.use { it.write(header); it.write(pcmBytes) }
                } else {
                    val dir = getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: filesDir
                    FileOutputStream(File(dir, fileName)).use { it.write(header); it.write(pcmBytes) }
                }
                runOnUiThread { Toast.makeText(this, "✅ ذخیره شد: $fileName", Toast.LENGTH_LONG).show() }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "❌ خطا در ذخیره: ${e.message}", Toast.LENGTH_LONG).show() }
            }
        }
    }

    override fun onDestroy() {
        stopPlayback()
        executor.shutdownNow()
        super.onDestroy()
    }
}
