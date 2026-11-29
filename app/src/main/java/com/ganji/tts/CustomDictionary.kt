package com.ganji.tts

import android.content.Context
import org.json.JSONObject

object CustomDictionary {
    private const val PREF_NAME = "ganji_custom_dict"
    private const val KEY_JSON = "entries_json"
    private val lock = Any()
    private var cache: LinkedHashMap<String, String>? = null

    private val defaultEntries = linkedMapOf(
        "Wi-Fi" to "وای‌فای", "TTS" to "تی تی اِس", "PDF" to "پی دی اِف",
        "VPN" to "وی پی اِن", "AI" to "اِی آی", "Android" to "اَندروید",
        "Telegram" to "تِلِگرام", "WhatsApp" to "واتساپ",
        "Instagram" to "اینستاگرام", "YouTube" to "یوتیوب", "Google" to "گوگِل"
    )

    fun getAll(context: Context): LinkedHashMap<String, String> = synchronized(lock) {
        cache?.let { return LinkedHashMap(it) }
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val map = LinkedHashMap<String, String>()
        if (!prefs.contains(KEY_JSON)) {
            map.putAll(defaultEntries)
            saveLocked(context, map)
        } else {
            val obj = JSONObject(prefs.getString(KEY_JSON, "{}") ?: "{}")
            for (k in obj.keys()) map[k] = obj.getString(k)
        }
        cache = map
        LinkedHashMap(map)
    }

    fun put(context: Context, word: String, pronunciation: String) {
        val w = word.trim(); val p = pronunciation.trim()
        if (w.isEmpty() || p.isEmpty()) return
        synchronized(lock) {
            val map = getAll(context)
            map[w] = p
            cache = map
            saveLocked(context, map)
        }
    }

    fun remove(context: Context, word: String) = synchronized(lock) {
        val map = getAll(context)
        map.remove(word)
        cache = map
        saveLocked(context, map)
    }

    private fun saveLocked(context: Context, map: Map<String, String>) {
        val obj = JSONObject()
        for ((k, v) in map) obj.put(k, v)
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_JSON, obj.toString()).apply()
    }

    fun apply(context: Context, text: String): String {
        val entries = getAll(context)
        if (entries.isEmpty()) return text
        var out = text
        for (key in entries.keys.sortedByDescending { it.length }) {
            val rep = entries[key] ?: continue
            val pat = if (key.all { it.code < 128 }) {
                Regex("(?i)(?<![A-Za-z0-9])${Regex.escape(key)}(?![A-Za-z0-9])")
            } else {
                Regex("(?<![\\u0600-\\u06FF\\u200C])${Regex.escape(key)}(?![\\u0600-\\u06FF\\u200C])")
            }
            out = pat.replace(out, Regex.escapeReplacement(rep))
        }
        return out
    }
}
