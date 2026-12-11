package com.example.crm

import com.example.data.model.BotSettings

/**
 * Configurable settings for Stage 8 automated customer follow-ups and Jalali birthday reminders.
 * Default intervals: 5 min, 30 min, 3 hr, 1 day, 2 days, 4 days, 7 days (up to 7 reminders).
 */
data class FollowUpSettings(
    val enabled: Boolean = true,
    val maxReminders: Int = DEFAULT_MAX_REMINDERS,
    val intervalsMinutes: List<Long> = DEFAULT_INTERVALS_MINUTES,
    val birthdayReminderEnabled: Boolean = true,
    val birthdayDaysBefore: Int = DEFAULT_BIRTHDAY_DAYS_BEFORE
) {
    fun effectiveMaxReminders(): Int = maxReminders.coerceIn(MIN_REMINDERS, MAX_REMINDERS)

    fun effectiveIntervalsMinutes(): List<Long> {
        val cleaned = intervalsMinutes.map { it.coerceIn(MIN_INTERVAL_MINUTES, MAX_INTERVAL_MINUTES) }
        if (cleaned.isEmpty()) return DEFAULT_INTERVALS_MINUTES
        return if (cleaned.size >= MAX_REMINDERS) {
            cleaned.take(MAX_REMINDERS)
        } else {
            cleaned + DEFAULT_INTERVALS_MINUTES.drop(cleaned.size)
        }
    }

    fun effectiveBirthdayDaysBefore(): Int = birthdayDaysBefore.coerceIn(MIN_BIRTHDAY_DAYS_BEFORE, MAX_BIRTHDAY_DAYS_BEFORE)

    /**
     * Returns delay in minutes for the given 0-based reminder step, or null if [stepIndex] >= [effectiveMaxReminders].
     */
    fun delayMinutesForStep(stepIndex: Int): Long? {
        if (stepIndex < 0 || stepIndex >= effectiveMaxReminders()) return null
        val list = effectiveIntervalsMinutes()
        return list.getOrElse(stepIndex) { list.last() }
    }

    fun toIntervalsCsv(): String = effectiveIntervalsMinutes().joinToString(",")

    companion object {
        const val MIN_REMINDERS = 1
        const val MAX_REMINDERS = 7
        const val DEFAULT_MAX_REMINDERS = 7
        const val MIN_INTERVAL_MINUTES = 1L
        const val MAX_INTERVAL_MINUTES = 43_200L // 30 days
        const val MIN_BIRTHDAY_DAYS_BEFORE = 0
        const val MAX_BIRTHDAY_DAYS_BEFORE = 14
        const val DEFAULT_BIRTHDAY_DAYS_BEFORE = 3

        /** 5 min, 30 min, 3 hours, 1 day, 2 days, 4 days, 7 days */
        val DEFAULT_INTERVALS_MINUTES: List<Long> = listOf(
            5L,
            30L,
            180L,
            1_440L,
            2_880L,
            5_760L,
            10_080L
        )

        const val DEFAULT_INTERVALS_CSV: String = "5,30,180,1440,2880,5760,10080"

        fun parseIntervalsCsv(csv: String?): List<Long> {
            if (csv.isNullOrBlank()) return DEFAULT_INTERVALS_MINUTES
            val parsed = csv.split(",", "،", " ", ";")
                .mapNotNull { token ->
                    token.trim()
                        .replace('۰', '0').replace('۱', '1').replace('۲', '2')
                        .replace('۳', '3').replace('۴', '4').replace('۵', '5')
                        .replace('۶', '6').replace('۷', '7').replace('۸', '8').replace('۹', '9')
                        .toLongOrNull()
                        ?.coerceIn(MIN_INTERVAL_MINUTES, MAX_INTERVAL_MINUTES)
                }
            if (parsed.isEmpty()) return DEFAULT_INTERVALS_MINUTES
            return if (parsed.size >= MAX_REMINDERS) {
                parsed.take(MAX_REMINDERS)
            } else {
                parsed + DEFAULT_INTERVALS_MINUTES.drop(parsed.size)
            }
        }

        fun fromSettings(settings: BotSettings): FollowUpSettings = FollowUpSettings(
            enabled = settings.followUpEnabled,
            maxReminders = settings.followUpMaxCount.coerceIn(MIN_REMINDERS, MAX_REMINDERS),
            intervalsMinutes = parseIntervalsCsv(settings.followUpIntervalsMinutesCsv),
            birthdayReminderEnabled = settings.birthdayReminderEnabled,
            birthdayDaysBefore = settings.birthdayReminderDaysBefore.coerceIn(
                MIN_BIRTHDAY_DAYS_BEFORE,
                MAX_BIRTHDAY_DAYS_BEFORE
            )
        )

        fun formatMinutesFa(minutes: Long): String = when {
            minutes < 60L -> "$minutes دقیقه"
            minutes % 1440L == 0L -> "${minutes / 1440L} روز"
            minutes % 60L == 0L -> "${minutes / 60L} ساعت"
            minutes > 1440L -> {
                val days = minutes / 1440L
                val remHours = (minutes % 1440L) / 60L
                if (remHours > 0) "$days روز و $remHours ساعت" else "$days روز"
            }
            else -> {
                val hours = minutes / 60L
                val remMin = minutes % 60L
                "$hours ساعت و $remMin دقیقه"
            }
        }
    }
}
