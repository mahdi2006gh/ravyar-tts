package com.ganji.tts

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object CustomDictionary {
    private const val PREF_NAME = "ganji_custom_dict"
    private const val KEY_JSON = "entries_json"
    private const val KEY_LEGACY_EN_CLEANED = "legacy_en_defaults_cleaned_v1"
    private val lock = Any()
    private var cache: LinkedHashMap<String, String>? = null

    private var asciiWordMap: HashMap<String, String> = HashMap()
    private var persianWordMap: HashMap<String, String> = HashMap()
    private var specialRules: List<Pair<Regex, String>> = emptyList()
    private var indexReady = false

    private val tokenRegex = Regex("[\u0600-\u06FF\u200C]+|[A-Za-z0-9]+(?:[-'][A-Za-z0-9]+)*")

    // مدخل‌های پیش‌فرض قدیمی انگلیسی‌به‌فارسی (صرفاً برای پاک‌سازی یک‌باره‌ی امن هنگام ارتقا)
    private val legacyEnDefaults = mapOf(
        "Wi-Fi" to "وای‌فای", "TTS" to "تی تی اِس", "PDF" to "پی دی اِف",
        "VPN" to "وی پی اِن", "AI" to "اِی آی", "Android" to "اَندروید",
        "Telegram" to "تِلِگرام", "WhatsApp" to "واتساپ",
        "Instagram" to "اینستاگرام", "YouTube" to "یوتیوب", "Google" to "گوگِل"
    )

    private fun normKey(s: String): String = s.trim().replace('ي', 'ی').replace('ك', 'ک')

    private fun rebuildIndexLocked(map: Map<String, String>) {
        val aMap = HashMap<String, String>()
        val pMap = HashMap<String, String>()
        val specials = ArrayList<Pair<Regex, String>>()

        for (rawKey in map.keys.sortedByDescending { it.length }) {
            val rep = map[rawKey] ?: continue
            val key = normKey(rawKey)
            if (key.isEmpty()) continue
            if (tokenRegex.matches(key)) {
                if (key.all { it.code < 128 }) aMap[key.lowercase(Locale.ROOT)] = rep
                else pMap[key] = rep
            } else {
                val pat = if (key.all { it.code < 128 }) {
                    Regex("(?i)(?<![A-Za-z0-9])${Regex.escape(key)}(?![A-Za-z0-9])")
                } else {
                    Regex("(?<![\u0600-\u06FF\u200C])${Regex.escape(key)}(?![\u0600-\u06FF\u200C])")
                }
                specials.add(pat to rep)
            }
        }
        asciiWordMap = aMap
        persianWordMap = pMap
        specialRules = specials
        indexReady = true
    }

    private fun ensureLoadedLocked(context: Context): LinkedHashMap<String, String> {
        cache?.let {
            if (!indexReady) rebuildIndexLocked(it)
            return it
        }
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val map = LinkedHashMap<String, String>()
        if (!prefs.contains(KEY_JSON)) {
            saveLocked(context, map)
            prefs.edit().putBoolean(KEY_LEGACY_EN_CLEANED, true).apply()
        } else {
            try {
                val obj = JSONObject(prefs.getString(KEY_JSON, "{}") ?: "{}")
                for (k in obj.keys()) map[k] = obj.getString(k)
            } catch (_: Exception) {
                map.clear()
            }
            if (!prefs.getBoolean(KEY_LEGACY_EN_CLEANED, false)) {
                var removedAny = false
                for ((k, v) in legacyEnDefaults) {
                    if (map[k] == v) {
                        map.remove(k)
                        removedAny = true
                    }
                }
                if (removedAny) saveLocked(context, map)
                prefs.edit().putBoolean(KEY_LEGACY_EN_CLEANED, true).apply()
            }
        }
        cache = map
        rebuildIndexLocked(map)
        return map
    }

    fun getAll(context: Context): LinkedHashMap<String, String> = synchronized(lock) {
        LinkedHashMap(ensureLoadedLocked(context))
    }

    fun put(context: Context, word: String, pronunciation: String) {
        val w = word.trim(); val p = pronunciation.trim()
        if (w.isEmpty() || p.isEmpty()) return
        synchronized(lock) {
            val map = LinkedHashMap(ensureLoadedLocked(context))
            map[w] = p
            cache = map
            rebuildIndexLocked(map)
            saveLocked(context, map)
        }
    }

    fun remove(context: Context, word: String) = synchronized(lock) {
        val map = LinkedHashMap(ensureLoadedLocked(context))
        map.remove(word)
        cache = map
        rebuildIndexLocked(map)
        saveLocked(context, map)
    }

    fun resetToDefaults(context: Context) = synchronized(lock) {
        val map = LinkedHashMap<String, String>()
        cache = map
        rebuildIndexLocked(map)
        saveLocked(context, map)
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_LEGACY_EN_CLEANED, true).apply()
    }

    fun exportToJson(context: Context): String {
        val entries = getAll(context)
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        val arr = JSONArray()
        for ((k, v) in entries) {
            arr.put(JSONObject().put("source", k).put("target", v))
        }
        return JSONObject()
            .put("format", "ravyar-dictionary")
            .put("schemaVersion", 1)
            .put("exportedAt", sdf.format(Date()))
            .put("entries", arr)
            .toString(2)
    }

    private fun optText(obj: JSONObject, key: String): String =
        if (obj.isNull(key)) "" else obj.optString(key, "").trim()

    fun importFromText(context: Context, rawText: String, replaceAll: Boolean): Pair<Int, Int> {
        val clean = rawText.removePrefix("\uFEFF").trim()
        val incoming = LinkedHashMap<String, String>()
        when {
            clean.startsWith("{") -> {
                val root = JSONObject(clean)
                val arr = root.optJSONArray("entries")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        if (!item.optBoolean("enabled", true)) continue
                        val s = optText(item, "source").ifEmpty { optText(item, "word") }
                        val t = optText(item, "target").ifEmpty { optText(item, "pronunciation") }
                        if (s.isNotEmpty() && t.isNotEmpty()) incoming[s] = t
                    }
                } else {
                    for (k in root.keys()) {
                        val v = optText(root, k)
                        if (k.trim().isNotEmpty() && v.isNotEmpty()) incoming[k.trim()] = v
                    }
                }
            }
            clean.startsWith("[") -> {
                val arr = JSONArray(clean)
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    if (!item.optBoolean("enabled", true)) continue
                    val s = optText(item, "source").ifEmpty { optText(item, "word") }
                    val t = optText(item, "target").ifEmpty { optText(item, "pronunciation") }
                    if (s.isNotEmpty() && t.isNotEmpty()) incoming[s] = t
                }
            }
            else -> {
                for (line in clean.lines()) {
                    val ln = line.trim()
                    if (ln.isEmpty() || ln.startsWith("#")) continue
                    val parts = if ('\t' in ln) ln.split('\t', limit = 2) else ln.split(',', limit = 2)
                    if (parts.size == 2) {
                        val s = parts[0].trim().trim('"')
                        val t = parts[1].trim().trim('"')
                        if (s.equals("source", true) || s.equals("word", true)) continue
                        if (s.isNotEmpty() && t.isNotEmpty()) incoming[s] = t
                    }
                }
            }
        }
        if (incoming.isEmpty()) throw IllegalArgumentException("واژه معتبری در فایل پیدا نشد")
        synchronized(lock) {
            val map = if (replaceAll) LinkedHashMap() else LinkedHashMap(ensureLoadedLocked(context))
            var added = 0; var updated = 0
            for ((k, v) in incoming) {
                if (map.containsKey(k)) updated++ else added++
                map[k] = v
            }
            cache = map
            rebuildIndexLocked(map)
            saveLocked(context, map)
            return added to updated
        }
    }

    private fun saveLocked(context: Context, map: Map<String, String>) {
        val obj = JSONObject()
        for ((k, v) in map) obj.put(k, v)
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_JSON, obj.toString()).apply()
    }

    fun apply(context: Context, text: String): String {
        val aMap: HashMap<String, String>
        val pMap: HashMap<String, String>
        val specials: List<Pair<Regex, String>>
        synchronized(lock) {
            ensureLoadedLocked(context)
            aMap = asciiWordMap
            pMap = persianWordMap
            specials = specialRules
        }
        if (aMap.isEmpty() && pMap.isEmpty() && specials.isEmpty()) return text

        var out = text
        for ((pat, rep) in specials) {
            out = pat.replace(out, Regex.escapeReplacement(rep))
        }
        if (aMap.isNotEmpty() || pMap.isNotEmpty()) {
            out = tokenRegex.replace(out) { m ->
                val tok = m.value
                if (tok[0].code < 128) aMap[tok.lowercase(Locale.ROOT)] ?: tok
                else pMap[tok] ?: (if ('ي' in tok || 'ك' in tok) pMap[normKey(tok)] else null) ?: tok
            }
        }
        return out
    }
}
