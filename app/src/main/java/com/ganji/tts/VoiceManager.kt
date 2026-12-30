package com.ganji.tts

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipInputStream

data class VoiceItem(
    val id: String,
    val name: String,
    val isBuiltIn: Boolean,
    val isBilingual: Boolean = false,
)

sealed class PersianImportResult {
    data class Piper(val item: VoiceItem) : PersianImportResult()
    data class Cilla(val speakers: List<String>) : PersianImportResult()
}

object VoiceManager {
    const val BUILTIN_ID = "builtin_leda"
    const val BUILTIN_EN_ID = "builtin_en_integrated"
    private const val BUILTIN_NAME = "لدا (دوزبانه‌ی پیش‌فرض)"
    private const val BUILTIN_EN_NAME = "یکپارچه با صدای دوزبانه‌ی لدا"
    private const val PREF_NAME = "ravyar_voices_pref"
    private const val KEY_LIST = "voices_json"
    private const val KEY_ACTIVE = "active_voice_id"
    private const val KEY_EN_LIST = "en_voices_json"
    private const val KEY_EN_ACTIVE = "active_en_voice_id"
    private val lock = Any()

    private fun voicesRoot(context: Context): File = File(context.applicationContext.filesDir, "voices").apply { mkdirs() }
    fun getModelFile(context: Context, id: String): File = File(File(voicesRoot(context), id), "model.onnx")
    fun getConfigFile(context: Context, id: String): File = File(File(voicesRoot(context), id), "config.json")

    fun isVoiceBilingual(context: Context, id: String): Boolean {
        if (id == BUILTIN_ID) return true
        val cfg = getConfigFile(context, id)
        if (!cfg.isFile) return false
        return try {
            val obj = JSONObject(cfg.readText(Charsets.UTF_8))
            obj.optBoolean("bilingual", false) ||
                obj.optString("phoneme_style", "").equals("leda", ignoreCase = true)
        } catch (_: Exception) {
            false
        }
    }

    fun getActiveVoiceId(context: Context): String = synchronized(lock) {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val id = prefs.getString(KEY_ACTIVE, BUILTIN_ID) ?: BUILTIN_ID
        if (id == BUILTIN_ID || id == "builtin_mana") return@synchronized BUILTIN_ID
        if (getModelFile(context, id).exists()) id else BUILTIN_ID
    }

    fun getActiveVoiceName(context: Context): String =
        listVoices(context).firstOrNull { it.id == getActiveVoiceId(context) }?.name ?: BUILTIN_NAME

    fun getActivePersianDisplayName(context: Context): String {
        if (RavyarPrefs.getActiveFaEngine(context) == "cilla" && CillaStore.isReady(context)) {
            return "Cilla-Mini (${CillaStore.speakerDisplayName(RavyarPrefs.getCillaSpeaker(context))})"
        }
        return getActiveVoiceName(context)
    }

    fun setActiveVoice(context: Context, id: String) = synchronized(lock) {
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().putString(KEY_ACTIVE, id).apply()
    }

    fun listVoices(context: Context): List<VoiceItem> = synchronized(lock) {
        val out = ArrayList<VoiceItem>()
        out.add(VoiceItem(BUILTIN_ID, BUILTIN_NAME, isBuiltIn = true, isBilingual = true))
        val arr = JSONArray(context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getString(KEY_LIST, "[]") ?: "[]")
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").trim()
            val name = obj.optString("name", "").trim()
            if (id.isNotEmpty() && name.isNotEmpty() && getModelFile(context, id).exists()) {
                out.add(VoiceItem(id, name, isBuiltIn = false, isBilingual = isVoiceBilingual(context, id)))
            }
        }
        out
    }

    private fun saveCustomListLocked(context: Context, items: List<VoiceItem>) {
        val arr = JSONArray()
        for (it in items) if (!it.isBuiltIn) arr.put(JSONObject().put("id", it.id).put("name", it.name))
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().putString(KEY_LIST, arr.toString()).apply()
    }

    fun deleteVoice(context: Context, id: String) = synchronized(lock) {
        if (id == BUILTIN_ID) return
        val wasActive = getActiveVoiceId(context) == id
        if (wasActive) setActiveVoice(context, BUILTIN_ID)
        File(voicesRoot(context), id).deleteRecursively()
        saveCustomListLocked(context, listVoices(context).filter { it.id != id })
    }

    private fun enVoicesRoot(context: Context): File = File(context.applicationContext.filesDir, "voices_en").apply { mkdirs() }
    fun getEnglishModelFile(context: Context, id: String): File = File(File(enVoicesRoot(context), id), "model.onnx")
    fun getEnglishConfigFile(context: Context, id: String): File = File(File(enVoicesRoot(context), id), "config.json")

    fun getActiveEnglishVoiceId(context: Context): String = synchronized(lock) {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val id = prefs.getString(KEY_EN_ACTIVE, BUILTIN_EN_ID) ?: BUILTIN_EN_ID
        if (id == BUILTIN_EN_ID || id == "builtin_en_lessac") return@synchronized BUILTIN_EN_ID
        if (getEnglishModelFile(context, id).exists()) id else BUILTIN_EN_ID
    }

    fun hasCustomEnglishVoiceActive(context: Context): Boolean {
        val id = getActiveEnglishVoiceId(context)
        return id != BUILTIN_EN_ID && getEnglishModelFile(context, id).isFile
    }

    fun getActiveEnglishVoiceName(context: Context): String {
        val id = getActiveEnglishVoiceId(context)
        if (id != BUILTIN_EN_ID) {
            return listEnglishVoices(context).firstOrNull { it.id == id }?.name ?: BUILTIN_EN_NAME
        }
        val activeFaEng = RavyarPrefs.getActiveFaEngine(context)
        val activeFaId = getActiveVoiceId(context)
        return if (activeFaEng == "piper" && isVoiceBilingual(context, activeFaId)) {
            BUILTIN_EN_NAME
        } else {
            "بدون صدای انگلیسی مجزا"
        }
    }

    fun setActiveEnglishVoice(context: Context, id: String) = synchronized(lock) {
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().putString(KEY_EN_ACTIVE, id).apply()
    }

    fun listEnglishVoices(context: Context): List<VoiceItem> = synchronized(lock) {
        val out = ArrayList<VoiceItem>()
        out.add(VoiceItem(BUILTIN_EN_ID, BUILTIN_EN_NAME, isBuiltIn = true, isBilingual = false))
        val arr = JSONArray(context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getString(KEY_EN_LIST, "[]") ?: "[]")
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").trim()
            val name = obj.optString("name", "").trim()
            if (id.isNotEmpty() && name.isNotEmpty() && getEnglishModelFile(context, id).exists()) {
                out.add(VoiceItem(id, name, isBuiltIn = false, isBilingual = false))
            }
        }
        out
    }

    private fun saveCustomEnListLocked(context: Context, items: List<VoiceItem>) {
        val arr = JSONArray()
        for (it in items) if (!it.isBuiltIn) arr.put(JSONObject().put("id", it.id).put("name", it.name))
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().putString(KEY_EN_LIST, arr.toString()).apply()
    }

    fun deleteEnglishVoice(context: Context, id: String) = synchronized(lock) {
        if (id == BUILTIN_EN_ID) return
        val wasActive = getActiveEnglishVoiceId(context) == id
        if (wasActive) setActiveEnglishVoice(context, BUILTIN_EN_ID)
        File(enVoicesRoot(context), id).deleteRecursively()
        saveCustomEnListLocked(context, listEnglishVoices(context).filter { it.id != id })
    }

    private fun queryDisplayName(context: Context, uri: Uri): String {
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() }?.let { return it }
            }
        } catch (_: Exception) {}
        return uri.lastPathSegment?.substringAfterLast('/') ?: "صدای جدید"
    }

    private fun cleanVoiceName(raw: String): String = raw
        .replace(Regex("(?i)\\.(zip|onnx)$"), "")
        .replace(Regex("(?i)^(ravyar[-_]?voice[-_]?|vits[-_]?piper[-_]?|fa[_-]?ir[-_]?|en[_-]?us[-_]?|en[_-]?gb[-_]?)"), "")
        .replace(Regex("(?i)[-_]?(medium|low|high|fp16|int8|safe)$"), "")
        .replace('_', ' ').replace('-', ' ').trim().ifEmpty { "صدای جدید" }

    private fun isZipFile(file: File): Boolean = try {
        val magic = ByteArray(2)
        FileInputStream(file).use { it.read(magic) >= 2 && magic[0] == 0x50.toByte() && magic[1] == 0x4B.toByte() }
    } catch (_: Exception) { false }

    private fun isCillaZip(file: File): Boolean = try {
        ZipInputStream(FileInputStream(file)).use { zis ->
            var hasTok = false; var hasModel = false
            var e = zis.nextEntry
            while (e != null) {
                val n = e.name.lowercase(Locale.ROOT)
                if (!e.isDirectory && !n.contains("__macosx")) {
                    if (n.endsWith("tokenizer.json")) hasTok = true
                    if (n.endsWith("model.safetensors") || n.endsWith("model.q8.gguf")) hasModel = true
                }
                zis.closeEntry(); e = zis.nextEntry
            }
            hasTok && hasModel
        }
    } catch (_: Exception) { false }

    fun importPersianSmart(context: Context, uri: Uri): PersianImportResult {
        val appCtx = context.applicationContext
        val rawName = queryDisplayName(appCtx, uri)
        val tmpFile = File(appCtx.cacheDir, "ravyar_fa_import_${System.currentTimeMillis()}.tmp")
        try {
            appCtx.contentResolver.openInputStream(uri)?.use { inp ->
                FileOutputStream(tmpFile).use { out -> inp.copyTo(out, 65536) }
            } ?: throw IllegalArgumentException("دسترسی به فایل ممکن نشد")
            if (tmpFile.length() < 500_000L) throw IllegalArgumentException("حجم فایل برای مدل صوتی بیش از حد کم است")

            if (isZipFile(tmpFile) && isCillaZip(tmpFile)) {
                val speakers = CillaStore.importFromZipFile(appCtx, tmpFile)
                return PersianImportResult.Cilla(speakers)
            }

            val item = installPiperFromTemp(appCtx, tmpFile, rawName, isEnglish = false)
            RavyarPrefs.setActiveFaEngine(appCtx, "piper")
            return PersianImportResult.Piper(item)
        } finally {
            tmpFile.delete()
        }
    }

    fun importEnglishVoice(context: Context, uri: Uri): VoiceItem {
        val appCtx = context.applicationContext
        val rawName = queryDisplayName(appCtx, uri)
        val tmpFile = File(appCtx.cacheDir, "ravyar_en_import_${System.currentTimeMillis()}.tmp")
        try {
            appCtx.contentResolver.openInputStream(uri)?.use { inp ->
                FileOutputStream(tmpFile).use { out -> inp.copyTo(out, 65536) }
            } ?: throw IllegalArgumentException("دسترسی به فایل ممکن نشد")
            if (tmpFile.length() < 500_000L) throw IllegalArgumentException("حجم فایل برای مدل صوتی بیش از حد کم است")
            return installPiperFromTemp(appCtx, tmpFile, rawName, isEnglish = true)
        } finally {
            tmpFile.delete()
        }
    }

    private fun installPiperFromTemp(appCtx: Context, tmpFile: File, rawName: String, isEnglish: Boolean): VoiceItem {
        val id = (if (isEnglish) "en_" else "v_") + System.currentTimeMillis()
        val root = if (isEnglish) enVoicesRoot(appCtx) else voicesRoot(appCtx)
        val targetDir = File(root, id).apply { mkdirs() }
        val modelOut = File(targetDir, "model.onnx")
        val cfgOut = File(targetDir, "config.json")
        try {
            if (isZipFile(tmpFile)) {
                var foundModel = false
                var foundConfig = false
                var configIsPreferred = false
                ZipInputStream(FileInputStream(tmpFile)).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val ename = entry.name.lowercase(Locale.ROOT)
                        if (!entry.isDirectory && !ename.contains("__macosx")) {
                            val base = ename.substringAfterLast('/')
                            when {
                                !foundModel && ename.endsWith(".onnx") -> {
                                    FileOutputStream(modelOut).use { zis.copyTo(it, 65536) }; foundModel = true
                                }
                                ename.endsWith(".json") -> {
                                    val isPref = base.endsWith(".onnx.json") || base == "config.json" || base == "leda_config.json"
                                    if (!foundConfig || (isPref && !configIsPreferred)) {
                                        FileOutputStream(cfgOut).use { zis.copyTo(it, 65536) }
                                        foundConfig = true
                                        configIsPreferred = isPref
                                    }
                                }
                            }
                        }
                        zis.closeEntry(); entry = zis.nextEntry
                    }
                }
                if (!foundModel || modelOut.length() < 500_000L) throw IllegalArgumentException("فایل مدل .onnx داخل بسته ZIP پیدا نشد")
            } else {
                tmpFile.copyTo(modelOut, overwrite = true)
            }

            var displayName = cleanVoiceName(rawName)
            var bilingual = false
            if (cfgOut.exists()) {
                try {
                    val obj = JSONObject(cfgOut.readText(Charsets.UTF_8))
                    val cfgName = obj.optString("name", "").trim()
                    if (cfgName.isNotEmpty()) displayName = cfgName
                    bilingual = !isEnglish && (
                        obj.optBoolean("bilingual", false) ||
                            obj.optString("phoneme_style", "").equals("leda", ignoreCase = true)
                    )
                } catch (_: Exception) { cfgOut.delete() }
            }

            val item = VoiceItem(id, displayName, isBuiltIn = false, isBilingual = bilingual)
            synchronized(lock) {
                if (isEnglish) {
                    val list = listEnglishVoices(appCtx).toMutableList(); list.add(item); saveCustomEnListLocked(appCtx, list)
                } else {
                    val list = listVoices(appCtx).toMutableList(); list.add(item); saveCustomListLocked(appCtx, list)
                }
            }
            return item
        } catch (e: Exception) {
            targetDir.deleteRecursively(); throw e
        }
    }
}
