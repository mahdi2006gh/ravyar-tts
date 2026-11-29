package com.ganji.tts

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    @Volatile
    private var stopRequested = false
    private var currentTrack: AudioTrack? = null

    private lateinit var statusText: TextView
    private lateinit var inputBox: EditText
    private lateinit var speedLabel: TextView
    private lateinit var noiseLabel: TextView

    private var lengthScale = 1.05f
    private var noiseScale = 0.50f
    private val noiseW = 0.60f
    private var expressiveTone = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("ganji_prefs", MODE_PRIVATE)
        lengthScale = prefs.getFloat("length_scale", 1.05f)
        noiseScale = prefs.getFloat("noise_scale", 0.50f)
        expressiveTone = prefs.getBoolean("expressive_tone", true)

        val root = ScrollView(this).apply { layoutDirection = View.LAYOUT_DIRECTION_RTL }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 32, 40, 32)
        }

        statusText = TextView(this).apply {
            text = "در حال بارگذاری مدل‌های فارسی..."
            textSize = 15f
            setPadding(0, 0, 0, 16)
        }

        inputBox = EditText(this).apply {
            hint = "متن فارسی خود را اینجا بنویسید..."
            setText("سلام! آیا امروز ساعت ۱۴:۳۰ جلسه داریم؟ هوای تهران ۲۴.۵ درجه و احتمال بارش ۸۵٪ است. لطفاً فایل PDF را از طریق Wi-Fi بفرستید!")
            minLines = 5
            gravity = Gravity.TOP or Gravity.START
            textSize = 16f
        }

        speedLabel = TextView(this).apply {
            text = "کشش/سرعت خوانش: %.2f".format(lengthScale)
            setPadding(0, 20, 0, 4)
        }
        val speedBar = SeekBar(this).apply {
            max = 80
            progress = ((lengthScale - 0.70f) * 100f).toInt().coerceIn(0, 80)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    lengthScale = 0.70f + p / 100f
                    speedLabel.text = "کشش/سرعت خوانش: %.2f".format(lengthScale)
                    prefs.edit().putFloat("length_scale", lengthScale).apply()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }

        noiseLabel = TextView(this).apply {
            text = "میزان نویز/انعطاف صدا: %.2f".format(noiseScale)
            setPadding(0, 14, 0, 4)
        }
        val noiseBar = SeekBar(this).apply {
            max = 50
            progress = ((noiseScale - 0.20f) * 100f).toInt().coerceIn(0, 50)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    noiseScale = 0.20f + p / 100f
                    noiseLabel.text = "میزان نویز/انعطاف صدا: %.2f".format(noiseScale)
                    prefs.edit().putFloat("noise_scale", noiseScale).apply()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }

        val expressiveCheck = CheckBox(this).apply {
            text = "لحن هوشمند برای جملات پرسشی (؟) و تعجبی (!)"
            isChecked = expressiveTone
            setPadding(0, 14, 0, 14)
            setOnCheckedChangeListener { _, checked ->
                expressiveTone = checked
                prefs.edit().putBoolean("expressive_tone", checked).apply()
            }
        }

        val btnSpeak = Button(this).apply {
            text = "▶ پخش صدا"
            textSize = 16f
            setOnClickListener { speakText(inputBox.text.toString()) }
        }
        val btnStop = Button(this).apply {
            text = "⏹ توقف"
            textSize = 16f
            setOnClickListener { stopPlayback() }
        }
        val btnDict = Button(this).apply {
            text = "📖 دیکشنری تلفظ شخصی"
            textSize = 15f
            setOnClickListener { showDictionaryDialog() }
        }
        val btnSave = Button(this).apply {
            text = "💾 ذخیره فایل WAV در Downloads"
            textSize = 15f
            setOnClickListener { saveWav(inputBox.text.toString()) }
        }
        val btnSettings = Button(this).apply {
            text = "⚙ انتخاب به عنوان موتور TTS پیش‌فرض گوشی"
            textSize = 14f
            setOnClickListener {
                try {
                    startActivity(Intent("com.android.settings.TTS_SETTINGS"))
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "از تنظیمات گوشی وارد بخش Text-to-speech شوید", Toast.LENGTH_LONG).show()
                }
            }
        }

        layout.addView(statusText)
        layout.addView(inputBox)
        layout.addView(speedLabel)
        layout.addView(speedBar)
        layout.addView(noiseLabel)
        layout.addView(noiseBar)
        layout.addView(expressiveCheck)
        layout.addView(btnSpeak)
        layout.addView(btnStop)
        layout.addView(btnDict)
        layout.addView(btnSave)
        layout.addView(btnSettings)
        root.addView(layout)
        setContentView(root)

        executor.execute {
            try {
                TtsEngine.ensureInitialized(applicationContext)
                runOnUiThread { statusText.text = "✅ نسخه ۲ (اعداد، دیکشنری و لحن هوشمند) آماده است." }
            } catch (e: Exception) {
                runOnUiThread { statusText.text = "خطا در بارگذاری: ${e.message}" }
            }
        }
    }

    private fun showDictionaryDialog() {
        val scroll = ScrollView(this).apply { layoutDirection = View.LAYOUT_DIRECTION_RTL }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 24, 36, 24)
        }

        val wordInput = EditText(this).apply { hint = "کلمه اصلی (مثلاً: تست یا Wi-Fi)" }
        val pronInput = EditText(this).apply { hint = "تلفظ دلخواه (مثلاً: تُست یا وای‌فای)" }
        val listLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        fun refreshList() {
            listLayout.removeAllViews()
            val all = CustomDictionary.getAll(this)
            for ((k, v) in all) {
                val row = Button(this).apply {
                    text = "$k  ⬅  $v   (برای حذف بزنید)"
                    textSize = 13f
                    setOnClickListener {
                        CustomDictionary.remove(this@MainActivity, k)
                        refreshList()
                        Toast.makeText(this@MainActivity, "«$k» حذف شد", Toast.LENGTH_SHORT).show()
                    }
                }
                listLayout.addView(row)
            }
        }

        val btnAdd = Button(this).apply {
            text = "➕ افزودن به دیکشنری"
            setOnClickListener {
                val w = wordInput.text.toString().trim()
                val p = pronInput.text.toString().trim()
                if (w.isNotEmpty() && p.isNotEmpty()) {
                    CustomDictionary.put(this@MainActivity, w, p)
                    wordInput.setText("")
                    pronInput.setText("")
                    refreshList()
                    Toast.makeText(this@MainActivity, "ذخیره شد: $w ⬅ $p", Toast.LENGTH_SHORT).show()
                }
            }
        }
        val btnTest = Button(this).apply {
            text = "🔊 تست تلفظ"
            setOnClickListener {
                val p = pronInput.text.toString().trim()
                if (p.isNotEmpty()) speakText(p)
            }
        }

        container.addView(wordInput)
        container.addView(pronInput)
        container.addView(btnAdd)
        container.addView(btnTest)
        container.addView(TextView(this).apply {
            text = "\nواژه‌های ثبت‌شده:"
            textSize = 14f
        })
        container.addView(listLayout)
        refreshList()
        scroll.addView(container)

        AlertDialog.Builder(this)
            .setTitle("دیکشنری تلفظ شخصی")
            .setView(scroll)
            .setPositiveButton("بستن", null)
            .show()
    }

    private fun stopPlayback() {
        stopRequested = true
        try {
            currentTrack?.pause()
            currentTrack?.flush()
            currentTrack?.release()
        } catch (_: Exception) {}
        currentTrack = null
    }

    private fun speakText(text: String) {
        stopPlayback()
        stopRequested = false
        executor.execute {
            try {
                runOnUiThread { statusText.text = "⏳ در حال پردازش و خوانش..." }
                TtsEngine.ensureInitialized(applicationContext)
                val sentences = TtsEngine.prepareSentences(applicationContext, text)
                if (sentences.isEmpty()) return@execute

                val sr = TtsEngine.sampleRate
                val minBuf = AudioTrack.getMinBufferSize(
                    sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(4096)

                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sr)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                currentTrack = track
                track.play()

                for ((chunk, punct) in sentences) {
                    if (stopRequested) break
                    val samples = TtsEngine.synthesizeChunk(chunk, punct, noiseScale, lengthScale, noiseW, expressiveTone)
                    if (stopRequested) break
                    val pcm = TtsEngine.floatToPcm16(samples)
                    track.write(pcm, 0, pcm.size)

                    val pauseSec = TtsEngine.pauseForPunct(punct)
                    val silence = ByteArray((sr * pauseSec).toInt() * 2)
                    if (!stopRequested) track.write(silence, 0, silence.size)
                }
                track.stop()
                track.release()
                currentTrack = null
                runOnUiThread { statusText.text = "✅ آماده خواندن" }
            } catch (e: Exception) {
                runOnUiThread { statusText.text = "خطا: ${e.message}" }
            }
        }
    }

    private fun saveWav(text: String) {
        executor.execute {
            try {
                runOnUiThread { statusText.text = "⏳ در حال ساخت فایل صوتی..." }
                TtsEngine.ensureInitialized(applicationContext)
                val sentences = TtsEngine.prepareSentences(applicationContext, text)
                val sr = TtsEngine.sampleRate
                val pcmOut = ByteArrayOutputStream()

                for ((chunk, punct) in sentences) {
                    val samples = TtsEngine.synthesizeChunk(chunk, punct, noiseScale, lengthScale, noiseW, expressiveTone)
                    pcmOut.write(TtsEngine.floatToPcm16(samples))
                    val pauseSec = TtsEngine.pauseForPunct(punct)
                    pcmOut.write(ByteArray((sr * pauseSec).toInt() * 2))
                }

                val pcmBytes = pcmOut.toByteArray()
                val header = TtsEngine.createWavHeader(pcmBytes.size, sr)
                val fileName = "ganji_tts_${System.currentTimeMillis()}.wav"

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                        put(MediaStore.Downloads.MIME_TYPE, "audio/wav")
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    }
                    val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
                    contentResolver.openOutputStream(uri)!!.use {
                        it.write(header)
                        it.write(pcmBytes)
                    }
                } else {
                    val dir = getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: filesDir
                    FileOutputStream(File(dir, fileName)).use {
                        it.write(header)
                        it.write(pcmBytes)
                    }
                }

                runOnUiThread {
                    statusText.text = "✅ ذخیره شد: $fileName"
                    Toast.makeText(this@MainActivity, "فایل $fileName در Downloads ذخیره شد", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                runOnUiThread { statusText.text = "خطای ذخیره: ${e.message}" }
            }
        }
    }

    override fun onDestroy() {
        stopPlayback()
        super.onDestroy()
    }
}
