package com.example.crm

import java.util.Calendar
import java.util.TimeZone

/**
 * Pure deterministic Jalali (Solar Hijri) calendar utilities for Iran Standard Time (UTC+03:30)
 * used by Stage 8 birthday reminders and financial ledger date formatting.
 */
object JalaliCalendarUtil {

    data class JalaliDate(val year: Int, val month: Int, val day: Int) {
        fun format(): String = "%04d/%02d/%02d".format(year, month, day)
    }

    private val IRAN_TZ: TimeZone = TimeZone.getTimeZone("Asia/Tehran")

    private val PERSIAN_MONTH_NAMES = listOf(
        "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
        "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند"
    )

    /**
     * Converts Gregorian (gy, gm [1..12], gd [1..31]) to Jalali (jy, jm [1..12], jd [1..31]).
     * Standard Kazemi/Borkowski algorithm accurate across 1900..2100.
     */
    fun gregorianToJalali(gy: Int, gm: Int, gd: Int): JalaliDate {
        val gDaysInMonth = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
        val gy2 = if (gm > 2) gy + 1 else gy
        var days = 355666 + (365 * gy) + ((gy2 + 3) / 4) - ((gy2 + 99) / 100) + ((gy2 + 399) / 400) + gd + gDaysInMonth[gm - 1]
        var jy = -1595 + (33 * (days / 12053))
        days %= 12053
        jy += 4 * (days / 1461)
        days %= 1461
        if (days > 365) {
            jy += (days - 1) / 365
            days = (days - 1) % 365
        }
        val jm: Int
        val jd: Int
        if (days < 186) {
            jm = 1 + (days / 31)
            jd = 1 + (days % 31)
        } else {
            jm = 7 + ((days - 186) / 30)
            jd = 1 + ((days - 186) % 30)
        }
        return JalaliDate(jy, jm, jd)
    }

    fun epochMsToJalali(epochMs: Long): JalaliDate {
        val cal = Calendar.getInstance(IRAN_TZ).apply { timeInMillis = epochMs }
        return gregorianToJalali(
            gy = cal.get(Calendar.YEAR),
            gm = cal.get(Calendar.MONTH) + 1,
            gd = cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    fun currentJalaliYear(epochMs: Long = System.currentTimeMillis()): Int =
        epochMsToJalali(epochMs).year

    fun isJalaliLeapYear(jy: Int): Boolean {
        val breaks = intArrayOf(-61, 9, 38, 199, 426, 686, 756, 818, 1111, 1181, 1210, 1635, 2060, 2097, 2192, 2262, 2324, 2394, 2456, 3178)
        var jp = breaks[0]
        var jump = 0
        for (i in 1 until breaks.size) {
            val jm = breaks[i]
            jump = jm - jp
            if (jy < jm) break
            jp = jm
        }
        var n = jy - jp
        if (jump - n < 6) n = n - jump + ((jump + 4) / 33) * 33
        var leap = (((n + 1) % 33) - 1) % 4
        if (leap == -1) leap = 4
        return leap == 0
    }

    fun daysInJalaliMonth(jy: Int, jm: Int): Int = when (jm) {
        in 1..6 -> 31
        in 7..11 -> 30
        12 -> if (isJalaliLeapYear(jy)) 30 else 29
        else -> 30
    }

    fun dayOfJalaliYear(date: JalaliDate): Int {
        var total = 0
        for (m in 1 until date.month) {
            total += daysInJalaliMonth(date.year, m)
        }
        return total + date.day
    }

    fun daysInJalaliYear(jy: Int): Int = if (isJalaliLeapYear(jy)) 366 else 365

    /**
     * Parses `YYYY/MM/DD` or `MM/DD` Jalali birth date string (supporting Persian digits and `-` or `/`).
     * Returns `Pair(month, day)` or null if invalid.
     */
    fun parseBirthMonthDay(birthDateJalali: String?): Pair<Int, Int>? {
        if (birthDateJalali.isNullOrBlank()) return null
        val normalized = birthDateJalali.trim()
            .replace('۰', '0').replace('۱', '1').replace('۲', '2')
            .replace('۳', '3').replace('۴', '4').replace('۵', '5')
            .replace('۶', '6').replace('۷', '7').replace('۸', '8').replace('۹', '9')
            .replace('-', '/').replace('.', '/')
        val parts = normalized.split('/').mapNotNull { it.trim().toIntOrNull() }
        val (month, day) = when (parts.size) {
            3 -> parts[1] to parts[2]
            2 -> parts[0] to parts[1]
            else -> return null
        }
        if (month !in 1..12 || day !in 1..31) return null
        if (month in 7..12 && day > 30) return null
        return month to day
    }

    /**
     * Computes `(daysUntilBirthday, targetCelebrationJalaliYear)` relative to [nowEpochMs].
     * - Returns `0` if today IS the birthday.
     * - Correctly handles Esfand -> Farvardin year wrap and Esfand 30 in non-leap years (celebrated on Esfand 29).
     */
    fun daysUntilNextJalaliBirthday(
        birthDateJalali: String?,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Pair<Int, Int>? {
        val (bMonth, bDay) = parseBirthMonthDay(birthDateJalali) ?: return null
        val today = epochMsToJalali(nowEpochMs)
        val todayDoy = dayOfJalaliYear(today)

        val clampedDayThisYear = bDay.coerceAtMost(daysInJalaliMonth(today.year, bMonth))
        val bdayThisYear = JalaliDate(today.year, bMonth, clampedDayThisYear)
        val bdayDoyThisYear = dayOfJalaliYear(bdayThisYear)

        return if (bdayDoyThisYear >= todayDoy) {
            (bdayDoyThisYear - todayDoy) to today.year
        } else {
            val nextYear = today.year + 1
            val clampedDayNextYear = bDay.coerceAtMost(daysInJalaliMonth(nextYear, bMonth))
            val bdayNextYear = JalaliDate(nextYear, bMonth, clampedDayNextYear)
            val remainingThisYear = daysInJalaliYear(today.year) - todayDoy
            (remainingThisYear + dayOfJalaliYear(bdayNextYear)) to nextYear
        }
    }

    fun formatJalaliDateTime(epochMs: Long): String {
        val cal = Calendar.getInstance(IRAN_TZ).apply { timeInMillis = epochMs }
        val j = gregorianToJalali(
            gy = cal.get(Calendar.YEAR),
            gm = cal.get(Calendar.MONTH) + 1,
            gd = cal.get(Calendar.DAY_OF_MONTH)
        )
        val hh = cal.get(Calendar.HOUR_OF_DAY).toString().padStart(2, '0')
        val mm = cal.get(Calendar.MINUTE).toString().padStart(2, '0')
        return "${j.year}/${j.month.toString().padStart(2, '0')}/${j.day.toString().padStart(2, '0')} - $hh:$mm"
    }

    fun monthNameFa(month: Int): String = PERSIAN_MONTH_NAMES.getOrElse(month - 1) { "" }
}
