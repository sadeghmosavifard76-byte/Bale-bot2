package com.example.ai

import com.example.data.model.AiProvider
import com.example.data.model.BotSettings

/**
 * Unified TTS provider enum shared across all three speech synthesis paths:
 * 1) Firebase AI Logic (Gemini)
 * 2) Direct Gemini API Key (generativelanguage.googleapis.com)
 * 3) OpenAI-compatible gateways (GapGPT, OpenAI ChatGPT, AvalAI, Liara, MetisAI)
 */
enum class TtsProvider(val faLabel: String) {
    FIREBASE_GEMINI("Firebase AI Logic (Gemini)"),
    DIRECT_GEMINI("کلید مستقیم Gemini"),
    OPENAI_COMPATIBLE("GapGPT / OpenAI");

    val isGeminiFamily: Boolean
        get() = this == FIREBASE_GEMINI || this == DIRECT_GEMINI

    companion object {
        fun fromRaw(raw: String?): TtsProvider =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: FIREBASE_GEMINI
    }
}

data class TtsVoiceOption(
    val voiceId: String,
    val titleFa: String,
    val toneFa: String
)

data class TtsModelOption(
    val modelId: String,
    val titleFa: String
)

/**
 * Single authoritative TTS configuration read by ALL three synthesis routes.
 * Eliminates hardcoded voice names ("Kore"/"nova") and prevents random voice switching.
 */
data class TtsConfig(
    val provider: TtsProvider = TtsProvider.FIREBASE_GEMINI,
    val model: String = TtsCatalog.DEFAULT_GEMINI_TTS_MODEL,
    val voiceName: String = TtsCatalog.DEFAULT_GEMINI_VOICE,
    val styleInstruction: String = TtsCatalog.DEFAULT_STYLE_INSTRUCTION,
    val speed: Float = TtsCatalog.DEFAULT_SPEED,
    val allowFallback: Boolean = false
) {
    fun effectiveModel(): String {
        val clean = model.trim()
        if (clean.isNotEmpty()) {
            val isOpenAiModel = clean.startsWith("gpt-", ignoreCase = true) || clean.startsWith("tts-", ignoreCase = true)
            val isGeminiModel = clean.startsWith("gemini-", ignoreCase = true)
            if (provider.isGeminiFamily && !isOpenAiModel) return clean
            if (!provider.isGeminiFamily && !isGeminiModel) return clean
        }
        return if (provider.isGeminiFamily) {
            TtsCatalog.DEFAULT_GEMINI_TTS_MODEL
        } else {
            TtsCatalog.DEFAULT_OPENAI_TTS_MODEL
        }
    }

    fun effectiveVoiceName(): String {
        val clean = voiceName.trim()
        val allowed = TtsCatalog.voicesFor(provider)
        val matched = allowed.firstOrNull { it.voiceId.equals(clean, ignoreCase = true) }
        return matched?.voiceId ?: TtsCatalog.defaultVoiceFor(provider)
    }

    fun effectiveStyleInstruction(): String =
        styleInstruction.trim().ifBlank { TtsCatalog.DEFAULT_STYLE_INSTRUCTION }

    fun effectiveSpeed(): Float = speed.coerceIn(TtsCatalog.MIN_SPEED, TtsCatalog.MAX_SPEED)

    companion object {
        fun fromSettings(settings: BotSettings): TtsConfig {
            val prov = settings.ttsProviderEnum()
            return TtsConfig(
                provider = prov,
                model = settings.ttsModel.trim().ifBlank { TtsCatalog.defaultModelFor(prov) },
                voiceName = settings.ttsVoiceName.trim().ifBlank { TtsCatalog.defaultVoiceFor(prov) },
                styleInstruction = settings.ttsStyleInstruction.trim().ifBlank { TtsCatalog.DEFAULT_STYLE_INSTRUCTION },
                speed = settings.ttsSpeed.coerceIn(TtsCatalog.MIN_SPEED, TtsCatalog.MAX_SPEED),
                allowFallback = settings.ttsAllowFallback
            )
        }
    }
}

data class TtsSynthesisResult(
    val audioBytes: ByteArray,
    val extension: String,
    val provider: TtsProvider,
    val model: String,
    val voiceName: String,
    val normalizedText: String,
    val sampleRate: Int = 24_000,
    val channels: Int = 1,
    val chunkCount: Int = 1,
    val isRawPcm16: Boolean = false
)

data class VoiceDispatchLogEntry(
    val timestampEpochMs: Long = System.currentTimeMillis(),
    val provider: String,
    val model: String,
    val voiceName: String,
    val format: String,
    val success: Boolean,
    val detailFa: String
)

object TtsCatalog {
    const val DEFAULT_GEMINI_TTS_MODEL = "gemini-3.1-flash-tts-preview"
    const val DEFAULT_DIRECT_GEMINI_TTS_MODEL = "gemini-2.5-flash-preview-tts"
    const val DEFAULT_OPENAI_TTS_MODEL = "gpt-4o-mini-tts"
    const val DEFAULT_GEMINI_VOICE = "Kore"
    const val DEFAULT_OPENAI_VOICE = "coral"
    const val DEFAULT_SPEED = 1.0f
    const val MIN_SPEED = 0.75f
    const val MAX_SPEED = 1.35f

    const val DEFAULT_STYLE_INSTRUCTION =
        "فارسی معیار، گرم، مطمئن، با سرعت طبیعی؛ یک فروشنده حرفه‌ای چرم"

    const val PREVIEW_SENTENCE_FA =
        "سلام، کیف دوشی کلاسیک زنانه چرم بزی با قیمت چهار میلیون و دویست و پنجاه هزار تومان موجود است."

    val DEFAULT_GEMINI_TTS_MODELS: List<TtsModelOption> = listOf(
        TtsModelOption("gemini-3.1-flash-tts-preview", "Gemini 3.1 Flash TTS (پیش‌فرض Firebase)"),
        TtsModelOption("gemini-2.5-flash-preview-tts", "Gemini 2.5 Flash TTS"),
        TtsModelOption("gemini-2.5-pro-preview-tts", "Gemini 2.5 Pro TTS (کیفیت استودیویی)")
    )

    val OPENAI_TTS_MODELS: List<TtsModelOption> = listOf(
        TtsModelOption("gpt-4o-mini-tts", "gpt-4o-mini-tts (پیشنهادی با دستور لحن)"),
        TtsModelOption("tts-1", "tts-1 (سریع و استاندارد)")
    )

    /** Complete catalog of all 30 official Gemini Prebuilt Voices */
    val GEMINI_PREBUILT_VOICES: List<TtsVoiceOption> = listOf(
        TtsVoiceOption("Kore", "Kore (کُره — پیش‌فرض)", "استوار، شفاف و حرفه‌ای"),
        TtsVoiceOption("Zephyr", "Zephyr (زِفیر)", "روشن، گرم و پرانرژی"),
        TtsVoiceOption("Puck", "Puck (پاک)", "شاداب، صمیمی و پویا"),
        TtsVoiceOption("Charon", "Charon (کارون)", "آرام، مطمئن و اطلاع‌رسان"),
        TtsVoiceOption("Fenrir", "Fenrir (فنریر)", "رسا و پرانرژی"),
        TtsVoiceOption("Leda", "Leda (لدا)", "جوان، لطیف و محترمانه"),
        TtsVoiceOption("Orus", "Orus (اوروس)", "محکم و باوقار"),
        TtsVoiceOption("Aoede", "Aoede (آئوده)", "دلنشین، روان و طبیعی"),
        TtsVoiceOption("Callirrhoe", "Callirrhoe (کالیروئه)", "راحت و خوش‌برخورد"),
        TtsVoiceOption("Autonoe", "Autonoe (آتونوئه)", "شفاف و روشن"),
        TtsVoiceOption("Enceladus", "Enceladus (انسلادوس)", "ملایم و نرم"),
        TtsVoiceOption("Iapetus", "Iapetus (یاپتوس)", "واضح و شمرده"),
        TtsVoiceOption("Umbriel", "Umbriel (آمبریل)", "آرام و خودمانی"),
        TtsVoiceOption("Algieba", "Algieba (الجبه)", "روان و یکدست"),
        TtsVoiceOption("Despina", "Despina (دسپینا)", "نرم، صیقلی و مجلسی"),
        TtsVoiceOption("Erinome", "Erinome (ارینومه)", "شفاف و دقیق"),
        TtsVoiceOption("Algenib", "Algenib (الجنب)", "بم، جدی و رسمی"),
        TtsVoiceOption("Rasalgethi", "Rasalgethi (راس‌الجثی)", "توضیحی و مشاوره‌محور"),
        TtsVoiceOption("Laomedeia", "Laomedeia (لائومدیا)", "پرانرژی و گرم"),
        TtsVoiceOption("Achernar", "Achernar (آخرالنهر)", "ملایم و صمیمی"),
        TtsVoiceOption("Alnilam", "Alnilam (النظام)", "قاطع و حرفه‌ای"),
        TtsVoiceOption("Schedar", "Schedar (صدر)", "متوازن و موقر"),
        TtsVoiceOption("Gacrux", "Gacrux (گاکروکس)", "پخته و بااعتمادبه‌نفس"),
        TtsVoiceOption("Pulcherrima", "Pulcherrima (پولکریما)", "صریح و پیشرو"),
        TtsVoiceOption("Achird", "Achird (آکیرد)", "دوستانه و دلگرم‌کننده"),
        TtsVoiceOption("Zubenelgenubi", "Zubenelgenubi (زبان‌الجنوبی)", "خودمانی و طبیعی"),
        TtsVoiceOption("Vindemiatrix", "Vindemiatrix (ویندمیاتریکس)", "آرام و مهربان"),
        TtsVoiceOption("Sadachbia", "Sadachbia (سعدالاخبیه)", "زنده و بانشاط"),
        TtsVoiceOption("Sadaltager", "Sadaltager (سعدالتاجر)", "دانا و فروش‌محور"),
        TtsVoiceOption("Sulafat", "Sulafat (سلحفات)", "گرم، نرم و قابل اعتماد")
    )

    /** Complete catalog of all 11 OpenAI TTS voices */
    val OPENAI_VOICES: List<TtsVoiceOption> = listOf(
        TtsVoiceOption("alloy", "alloy", "متعادل و شفاف"),
        TtsVoiceOption("ash", "ash", "واضح و حرفه‌ای"),
        TtsVoiceOption("ballad", "ballad", "گرم و روایی"),
        TtsVoiceOption("coral", "coral (پیشنهادی)", "صمیمی، گرم و طبیعی"),
        TtsVoiceOption("echo", "echo", "آرام و متین"),
        TtsVoiceOption("fable", "fable", "رسا و پرحرارت"),
        TtsVoiceOption("nova", "nova", "روشن و خوش‌برخورد"),
        TtsVoiceOption("onyx", "onyx", "بم و رسمی"),
        TtsVoiceOption("sage", "sage", "مطمئن و مشاوره‌ای"),
        TtsVoiceOption("shimmer", "shimmer", "نرم و لطیف"),
        TtsVoiceOption("verse", "verse", "پویا و محاوره‌ای")
    )

    fun voicesFor(provider: TtsProvider): List<TtsVoiceOption> =
        if (provider.isGeminiFamily) GEMINI_PREBUILT_VOICES else OPENAI_VOICES

    fun defaultVoiceFor(provider: TtsProvider): String =
        if (provider.isGeminiFamily) DEFAULT_GEMINI_VOICE else DEFAULT_OPENAI_VOICE

    fun defaultModelFor(provider: TtsProvider): String = when (provider) {
        TtsProvider.FIREBASE_GEMINI -> DEFAULT_GEMINI_TTS_MODEL
        TtsProvider.DIRECT_GEMINI -> DEFAULT_DIRECT_GEMINI_TTS_MODEL
        TtsProvider.OPENAI_COMPATIBLE -> DEFAULT_OPENAI_TTS_MODEL
    }

    fun modelsFor(
        provider: TtsProvider,
        dynamicGeminiModels: List<String> = emptyList()
    ): List<TtsModelOption> {
        if (!provider.isGeminiFamily) return OPENAI_TTS_MODELS
        val base = DEFAULT_GEMINI_TTS_MODELS.toMutableList()
        val seen = base.map { it.modelId.lowercase() }.toMutableSet()
        for (rawId in dynamicGeminiModels) {
            val clean = rawId.trim().removePrefix("models/")
            if (clean.isNotBlank() && seen.add(clean.lowercase())) {
                base.add(TtsModelOption(clean, "$clean (ListModels)"))
            }
        }
        return base
    }

    fun inferInitialProvider(
        aiProvider: AiProvider,
        hasGeminiKey: Boolean,
        isFirebaseReady: Boolean = false
    ): TtsProvider = when {
        aiProvider.usesExternalApi && aiProvider != AiProvider.ANTHROPIC_CLAUDE -> TtsProvider.OPENAI_COMPATIBLE
        hasGeminiKey -> TtsProvider.DIRECT_GEMINI
        isFirebaseReady -> TtsProvider.FIREBASE_GEMINI
        else -> TtsProvider.OPENAI_COMPATIBLE
    }

    fun speedHintFa(speed: Float): String = when {
        speed <= 0.85f -> "کمی آهسته‌تر و بسیار شمرده (سرعت ${"%.2f".format(speed)})"
        speed >= 1.15f -> "کمی سریع‌تر و پرانرژی (سرعت ${"%.2f".format(speed)})"
        else -> "با سرعت طبیعی (سرعت ${"%.2f".format(speed)})"
    }
}
