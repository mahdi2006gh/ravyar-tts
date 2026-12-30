package com.ganji.tts

import android.content.Context

object RavyarPrefs {
    private const val PREF_NAME = "ganji_prefs"
    const val CHANNEL_URL = "https://t.me/RavyarTTS"

    const val PUNCT_NONE = 0      // حداقل / طبیعی (بدون خواندن نام علائم)
    const val PUNCT_SYMBOLS = 1   // نمادهای مهم (@ # $ % & * + = / ...)
    const val PUNCT_MEDIUM = 2    // متوسط (نمادها + پرانتز، کروشه، گیومه، خط تیره)
    const val PUNCT_ALL = 3       // همه‌ی علائم (شامل نقطه، ویرگول، سوال، تعجب)

    const val DEFAULT_LEDA_NOISE = 0.550f

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun faPiperKey(voiceId: String): String = "fa_piper:$voiceId"
    fun faCillaKey(speaker: String): String = "fa_cilla:$speaker"
    fun enPiperKey(voiceId: String): String = "en_piper:$voiceId"

    fun getActiveFaEngine(ctx: Context): String = sp(ctx).getString("v2_active_fa_engine", "piper") ?: "piper"
    fun setActiveFaEngine(ctx: Context, engine: String) { sp(ctx).edit().putString("v2_active_fa_engine", engine).apply() }

    fun getCillaSpeaker(ctx: Context): String = sp(ctx).getString("v2_cilla_speaker", "parisa") ?: "parisa"
    fun setCillaSpeaker(ctx: Context, speaker: String) { sp(ctx).edit().putString("v2_cilla_speaker", speaker).apply() }

    fun isAutoSwitchEn(ctx: Context): Boolean = sp(ctx).getBoolean("v2_auto_switch_en", true)
    fun setAutoSwitchEn(ctx: Context, enabled: Boolean) { sp(ctx).edit().putBoolean("v2_auto_switch_en", enabled).apply() }

    // سرعت پویا به ازای هر مدل/صدا (با مهاجرت خودکار از نسخه‌های قبلی)
    fun getVoiceSpeed(ctx: Context, voiceKey: String): Float {
        val p = sp(ctx)
        val k = "v21_speed_$voiceKey"
        if (p.contains(k)) return p.getFloat(k, 1.0f).coerceIn(0.5f, 2.5f)
        val legacy = when {
            voiceKey == faPiperKey(VoiceManager.BUILTIN_ID) ->
                p.getFloat("v21_speed_fa_piper:builtin_mana", p.getFloat("v2_speed_fa_piper", 1.0f))
            voiceKey.startsWith("fa_cilla:") -> p.getFloat("v2_speed_fa_cilla", 1.0f)
            voiceKey == enPiperKey(VoiceManager.BUILTIN_EN_ID) -> p.getFloat("v2_speed_en_piper", 1.0f)
            else -> 1.0f
        }
        return legacy.coerceIn(0.5f, 2.5f)
    }

    fun setVoiceSpeed(ctx: Context, voiceKey: String, v: Float) {
        sp(ctx).edit().putFloat("v21_speed_$voiceKey", v.coerceIn(0.5f, 2.5f)).apply()
    }

    // پیچ (زیر و بمی) پویا به ازای هر مدل/صدا
    fun getVoicePitch(ctx: Context, voiceKey: String): Float =
        sp(ctx).getFloat("v21_pitch_$voiceKey", 1.0f).coerceIn(0.6f, 1.6f)

    fun setVoicePitch(ctx: Context, voiceKey: String, v: Float) {
        sp(ctx).edit().putFloat("v21_pitch_$voiceKey", v.coerceIn(0.6f, 1.6f)).apply()
    }

    // انعطاف و تنوع لحن پویا به ازای هر صدا (پیش‌فرض لدا: 0.55، قابل تغییر توسط کاربر در بازه 0.20 تا 0.80)
    fun getVoiceNoiseScale(ctx: Context, voiceKey: String, defaultVal: Float = DEFAULT_LEDA_NOISE): Float {
        val p = sp(ctx)
        val k = "v3_noise_$voiceKey"
        return if (p.contains(k)) {
            val saved = p.getFloat(k, defaultVal)
            val isLegacyDefault = kotlin.math.abs(saved - 0.667f) < 0.002f || kotlin.math.abs(saved - 0.600f) < 0.002f
            if (isLegacyDefault && !p.getBoolean("v302_noise_mig_$voiceKey", false)) {
                p.edit().putFloat(k, defaultVal).putBoolean("v302_noise_mig_$voiceKey", true).apply()
                defaultVal.coerceIn(0.20f, 0.85f)
            } else {
                saved.coerceIn(0.20f, 0.85f)
            }
        } else {
            defaultVal.coerceIn(0.20f, 0.85f)
        }
    }

    fun setVoiceNoiseScale(ctx: Context, voiceKey: String, v: Float) {
        sp(ctx).edit().putFloat("v3_noise_$voiceKey", v.coerceIn(0.20f, 0.85f)).apply()
    }

    fun resetVoiceParams(ctx: Context, voiceKey: String, defaultNoise: Float = DEFAULT_LEDA_NOISE) {
        sp(ctx).edit()
            .putFloat("v21_speed_$voiceKey", 1.0f)
            .putFloat("v21_pitch_$voiceKey", 1.0f)
            .putFloat("v3_noise_$voiceKey", defaultNoise.coerceIn(0.20f, 0.85f))
            .apply()
    }

    fun deleteVoiceParams(ctx: Context, voiceKey: String) {
        sp(ctx).edit()
            .remove("v21_speed_$voiceKey")
            .remove("v21_pitch_$voiceKey")
            .remove("v3_noise_$voiceKey")
            .apply()
    }

    // نگه‌داری برای سازگاری با کدهای قبلی
    fun getNoiseScale(ctx: Context): Float =
        getVoiceNoiseScale(ctx, faPiperKey(VoiceManager.getActiveVoiceId(ctx)), DEFAULT_LEDA_NOISE)

    fun setNoiseScale(ctx: Context, v: Float) {
        setVoiceNoiseScale(ctx, faPiperKey(VoiceManager.getActiveVoiceId(ctx)), v)
    }

    fun isExpressiveTone(ctx: Context): Boolean = sp(ctx).getBoolean("expressive_tone", true)
    fun setExpressiveTone(ctx: Context, v: Boolean) { sp(ctx).edit().putBoolean("expressive_tone", v).apply() }

    // تنظیمات خوانش: سطح علائم و نمادها + ایموجی + یکدست‌سازی بلندی صدا
    fun getPunctuationLevel(ctx: Context): Int = sp(ctx).getInt("v21_punct_level", PUNCT_NONE).coerceIn(PUNCT_NONE, PUNCT_ALL)
    fun setPunctuationLevel(ctx: Context, level: Int) { sp(ctx).edit().putInt("v21_punct_level", level.coerceIn(PUNCT_NONE, PUNCT_ALL)).apply() }

    fun isReadEmojis(ctx: Context): Boolean = sp(ctx).getBoolean("v21_read_emojis", true)
    fun setReadEmojis(ctx: Context, enabled: Boolean) { sp(ctx).edit().putBoolean("v21_read_emojis", enabled).apply() }

    fun isLoudnessMatch(ctx: Context): Boolean = sp(ctx).getBoolean("v21_loudness_match", true)
    fun setLoudnessMatch(ctx: Context, enabled: Boolean) { sp(ctx).edit().putBoolean("v21_loudness_match", enabled).apply() }

    // دیالوگ یک‌باره‌ی دعوت به کانال پروژه
    fun hasShownChannelPrompt(ctx: Context): Boolean = sp(ctx).getBoolean("v21_channel_prompt_shown", false)
    fun setChannelPromptShown(ctx: Context) { sp(ctx).edit().putBoolean("v21_channel_prompt_shown", true).apply() }

    fun punctuationLevelTitle(level: Int): String = when (level) {
        PUNCT_SYMBOLS -> "نمادهای مهم"
        PUNCT_MEDIUM -> "متوسط"
        PUNCT_ALL -> "همه‌ی علائم"
        else -> "حداقل (طبیعی)"
    }
}
