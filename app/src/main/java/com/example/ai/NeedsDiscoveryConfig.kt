package com.example.ai

import com.example.data.model.BotSettings
import org.json.JSONArray
import org.json.JSONObject

/**
 * Strict questioning order for customer needs discovery (Stage 6):
 * 1) نوع محصول و برای چه کسی (PRODUCT_RECIPIENT)
 * 2) کاربرد (USAGE)
 * 3) سایز و فرم پا — فقط برای کفش (SIZE_FOOT_WIDTH)
 * 4) رنگ و ست (COLOR_MATCHING)
 * 5) بودجه — فقط در صورت نیاز و مؤدبانه (BUDGET)
 */
enum class NeedsDiscoveryStep(
    val code: String,
    val titleFa: String,
    val shortHintFa: String
) {
    PRODUCT_RECIPIENT(
        code = "prod",
        titleFa = "نوع محصول و برای چه کسی",
        shortHintFa = "سؤال اول: محصول مدنظر و خرید برای خود یا هدیه"
    ),
    USAGE(
        code = "use",
        titleFa = "کاربرد و موقعیت استفاده",
        shortHintFa = "سؤال دوم: روزمره، اداری، مجلسی، دانشگاه یا سفر"
    ),
    SIZE_FOOT_WIDTH(
        code = "size",
        titleFa = "سایز و پهنای پا (فقط کفش)",
        shortHintFa = "سؤال سوم: فقط زمانی پرسیده می‌شود که محصول کفش باشد"
    ),
    COLOR_MATCHING(
        code = "col",
        titleFa = "رنگ و ست مورد علاقه",
        shortHintFa = "سؤال چهارم: رنگ دلخواه یا رنگ ست لباس و کفش"
    ),
    BUDGET(
        code = "bud",
        titleFa = "حدود بودجه (مؤدبانه)",
        shortHintFa = "سؤال پنجم: فقط در صورت نیاز برای تفکیک دقیق مدل‌ها"
    );

    companion object {
        val orderedSteps: List<NeedsDiscoveryStep> = listOf(
            PRODUCT_RECIPIENT,
            USAGE,
            SIZE_FOOT_WIDTH,
            COLOR_MATCHING,
            BUDGET
        )

        fun fromCode(raw: String?): NeedsDiscoveryStep? =
            entries.firstOrNull { it.code.equals(raw?.trim(), ignoreCase = true) || it.name.equals(raw?.trim(), ignoreCase = true) }
    }
}

data class NeedsQuestionTemplate(
    val step: NeedsDiscoveryStep,
    val questionTextFa: String,
    val quickOptions: List<String>
) {
    /** Always guarantees 3..5 non-blank quick button labels (excluding the automatic «چیز دیگه» button). */
    fun normalizedOptions(): List<String> {
        val cleaned = quickOptions.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(5).toMutableList()
        if (cleaned.size < 3) {
            val defaults = NeedsDiscoverySettings.defaultTemplateFor(step).quickOptions
            for (opt in defaults) {
                if (cleaned.size >= 3) break
                if (opt !in cleaned) cleaned.add(opt)
            }
        }
        return cleaned.take(5)
    }
}

data class NeedsDiscoverySettings(
    val enabled: Boolean = true,
    val maxQuestionsBeforeRecommendation: Int = DEFAULT_MAX_QUESTIONS,
    val questions: List<NeedsQuestionTemplate> = defaultQuestions()
) {
    fun effectiveMaxQuestions(): Int = maxQuestionsBeforeRecommendation.coerceIn(MIN_QUESTIONS, MAX_QUESTIONS)

    fun templateFor(step: NeedsDiscoveryStep): NeedsQuestionTemplate {
        val custom = questions.firstOrNull { it.step == step }
        val fallback = defaultTemplateFor(step)
        if (custom == null) return fallback
        return NeedsQuestionTemplate(
            step = step,
            questionTextFa = custom.questionTextFa.trim().ifBlank { fallback.questionTextFa },
            quickOptions = custom.normalizedOptions()
        )
    }

    fun toQuestionsJson(): String {
        val arr = JSONArray()
        NeedsDiscoveryStep.orderedSteps.forEach { step ->
            val tpl = templateFor(step)
            val optsArr = JSONArray()
            tpl.normalizedOptions().forEach { optsArr.put(it) }
            arr.put(
                JSONObject()
                    .put("step", step.code)
                    .put("question", tpl.questionTextFa)
                    .put("options", optsArr)
            )
        }
        return arr.toString()
    }

    companion object {
        const val MIN_QUESTIONS = 1
        const val MAX_QUESTIONS = 3
        const val DEFAULT_MAX_QUESTIONS = 3
        const val OTHER_BUTTON_LABEL = "✏️ چیز دیگه"

        fun defaultTemplateFor(step: NeedsDiscoveryStep): NeedsQuestionTemplate = when (step) {
            NeedsDiscoveryStep.PRODUCT_RECIPIENT -> NeedsQuestionTemplate(
                step = step,
                questionTextFa = "برای اینکه بهترین مدل چرم طبیعی را به شما پیشنهاد بدهم، دنبال چه محصولی هستید و برای خودتان می‌خواهید یا هدیه؟",
                quickOptions = listOf(
                    "کیف مردانه برای خودم",
                    "کیف زنانه برای خودم",
                    "کفش چرم طبیعی",
                    "هدیه شیک چرم"
                )
            )
            NeedsDiscoveryStep.USAGE -> NeedsQuestionTemplate(
                step = step,
                questionTextFa = "این محصول را بیشتر برای چه موقعیتی استفاده می‌کنید؟",
                quickOptions = listOf(
                    "استفاده روزمره",
                    "اداری و محل کار",
                    "مجلسی و مهمانی",
                    "دانشگاه یا سفر"
                )
            )
            NeedsDiscoveryStep.SIZE_FOOT_WIDTH -> NeedsQuestionTemplate(
                step = step,
                questionTextFa = "سایز پا و فرم پنجه چطور است تا راحت‌ترین قالب را پیشنهاد بدهم؟",
                quickOptions = listOf(
                    "سایز ۳۸ تا ۴۰ (استاندارد)",
                    "سایز ۴۱ تا ۴۲ (استاندارد)",
                    "سایز ۴۳ تا ۴۵ (استاندارد)",
                    "پنجه پهن / قالب راحت"
                )
            )
            NeedsDiscoveryStep.COLOR_MATCHING -> NeedsQuestionTemplate(
                step = step,
                questionTextFa = "کدام رنگ بیشتر به استایلتان می‌آید یا می‌خواهید با چه رنگی ست کنید؟",
                quickOptions = listOf(
                    "مشکی کلاسیک",
                    "قهوه‌ای و شکلاتی",
                    "عسلی و شتری",
                    "زرشکی یا سرمه‌ای"
                )
            )
            NeedsDiscoveryStep.BUDGET -> NeedsQuestionTemplate(
                step = step,
                questionTextFa = "اگر صلاح می‌دانید حدود بودجه‌تان را هم بفرمایید تا دقیقاً بهترین مدل‌های هم‌تراز را جدا کنم:",
                quickOptions = listOf(
                    "اقتصادی (تا ۲ میلیون)",
                    "میان‌رده (۲ تا ۴ میلیون)",
                    "خاص و لوکس (بالای ۴ میلیون)",
                    "کیفیت چرم مهم‌تر از قیمت است"
                )
            )
        }

        fun defaultQuestions(): List<NeedsQuestionTemplate> =
            NeedsDiscoveryStep.orderedSteps.map { defaultTemplateFor(it) }

        fun parseQuestionsJson(rawJson: String?): List<NeedsQuestionTemplate> {
            val clean = rawJson?.trim().orEmpty()
            if (clean.isEmpty()) return defaultQuestions()
            val parsedMap = LinkedHashMap<NeedsDiscoveryStep, NeedsQuestionTemplate>()
            runCatching {
                val arr = JSONArray(clean)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val step = NeedsDiscoveryStep.fromCode(obj.optString("step")) ?: continue
                    val q = obj.optString("question", "").trim()
                    val optsArr = obj.optJSONArray("options")
                    val opts = mutableListOf<String>()
                    if (optsArr != null) {
                        for (j in 0 until optsArr.length()) {
                            val item = optsArr.optString(j, "").trim()
                            if (item.isNotEmpty()) opts.add(item)
                        }
                    }
                    val fallback = defaultTemplateFor(step)
                    val tpl = NeedsQuestionTemplate(
                        step = step,
                        questionTextFa = q.ifBlank { fallback.questionTextFa },
                        quickOptions = if (opts.isEmpty()) fallback.quickOptions else opts
                    )
                    parsedMap[step] = tpl.copy(quickOptions = tpl.normalizedOptions())
                }
            }
            return NeedsDiscoveryStep.orderedSteps.map { step ->
                parsedMap[step] ?: defaultTemplateFor(step)
            }
        }

        fun fromSettings(settings: BotSettings): NeedsDiscoverySettings = NeedsDiscoverySettings(
            enabled = settings.needsDiscoveryEnabled,
            maxQuestionsBeforeRecommendation = settings.needsDiscoveryMaxQuestions.coerceIn(MIN_QUESTIONS, MAX_QUESTIONS),
            questions = parseQuestionsJson(settings.needsDiscoveryQuestionsJson)
        )
    }
}
