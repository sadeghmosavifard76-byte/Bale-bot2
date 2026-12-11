package com.example.ai

import java.math.BigInteger

/**
 * Persian Text Normalizer for high-quality, natural Persian TTS output:
 * 1) Strips URLs/links (with or without https://)
 * 2) Strips ALL emojis and pictorial symbols via full Unicode regex (preserving Persian ZWNJ \u200C!)
 * 3) Expands technical/measurement units and dimensions into spoken Persian
 * 4) Converts English/Arabic digits to Persian digits and converts prices & numbers to fluent Persian words
 *    (e.g., "4,250,000 تومان" -> "چهار میلیون و دویست و پنجاه هزار تومان")
 * 5) Splits long text strictly at sentence boundaries (never truncating mid-sentence or mid-word)
 */
object PersianTtsTextNormalizer {

    // Full URLs (http/https/www) and bare domain/path links (e.g. zarinp.al/shop, snapppay.ir/pay)
    private val URL_REGEX = Regex(
        """(?i)(?:https?://\S+|www\.\S+|\b[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.(?:ir|com|app|al|net|org|io|me|co|shop|store|online)(?:/\S*)?)"""
    )

    // Complete Unicode emoji & pictograph removal regex:
    // - Surrogate pairs (supplementary emoji planes U+1F000..U+1FFFF, regional flags, skin tones)
    // - Dingbats, Misc Symbols, Geometric Shapes, Arrows, Misc Technical (U+2300..U+27BF, U+2B00..U+2BFF)
    // - Unicode Other Symbols (\p{So}), Variation Selectors (U+FE0E/U+FE0F), Keycap combining (U+20E3)
    // - Zero-Width Joiner U+200D (used in emoji sequences) — NEVER removes Persian half-space ZWNJ U+200C!
    private val EMOJI_AND_SYMBOL_REGEX = Regex(
        """(?:[\uD83C-\uDBFF][\uDC00-\uDFFF]|\p{So}|[\u2600-\u27BF\u2300-\u23FF\u25A0-\u25FF\u2B00-\u2BFF\uFE0E\uFE0F\u20E3\u200D])+"""
    )

    // Markdown & decorative formatting markers
    private val DECORATIVE_MARKERS_REGEX = Regex("""[*#`_~•▪▫●○◆◇■□►◄▶◀━─═|]+""")

    // Dimension expressions like "30×20 cm" or "۳۰ x ۲۰"
    private val DIMENSION_REGEX = Regex(
        """([0-9۰-۹٠-٩]+(?:[.,/٫][0-9۰-۹٠-٩]+)?)\s*[×xX]\s*([0-9۰-۹٠-٩]+(?:[.,/٫][0-9۰-۹٠-٩]+)?)"""
    )

    // Number with optional thousand separators and optional decimal part (handles ASCII, Persian, Arabic digits)
    private val NUMBER_WITH_OPTIONAL_UNIT_REGEX = Regex(
        """(?<![a-zA-Z0-9۰-۹٠-٩])([0-9۰-۹٠-٩]{1,3}(?:[,٬][0-9۰-۹٠-٩]{3})+|[0-9۰-۹٠-٩]+)(?:([.٫/])([0-9۰-۹٠-٩]{1,3}))?(?![a-zA-Z0-9۰-۹٠-٩])"""
    )

    // Sentence boundary splitter (keeps punctuation attached to each sentence)
    private val SENTENCE_SPLIT_REGEX = Regex("""(?<=[.؟!؛\n])\s+""")

    private val ONES = arrayOf(
        "", "یک", "دو", "سه", "چهار", "پنج", "شش", "هفت", "هشت", "نه"
    )
    private val TEENS = arrayOf(
        "ده", "یازده", "دوازده", "سیزده", "چهارده", "پانزده", "شانزده", "هفده", "هجده", "نوزده"
    )
    private val TENS = arrayOf(
        "", "", "بیست", "سی", "چهل", "پنجاه", "شصت", "هفتاد", "هشتاد", "نود"
    )
    private val HUNDREDS = arrayOf(
        "", "صد", "دویست", "سیصد", "چهارصد", "پانصد", "ششصد", "هفتصد", "هشتصد", "نهصد"
    )
    private val SCALES = arrayOf(
        "", "هزار", "میلیون", "میلیارد", "تریلیون"
    )

    /** Converts English (0-9) and Arabic-Indic (٠-٩) digits to Persian digits (۰-۹). */
    fun englishDigitsToPersian(input: String): String {
        if (input.isEmpty()) return input
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                in '0'..'9' -> sb.append(('۰'.code + (ch - '0')).toChar())
                in '٠'..'٩' -> sb.append(('۰'.code + (ch - '٠')).toChar())
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /** Converts Persian/Arabic digits to ASCII digits (0-9). */
    fun toAsciiDigits(input: String): String {
        if (input.isEmpty()) return input
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                in '۰'..'۹' -> sb.append(('0'.code + (ch - '۰')).toChar())
                in '٠'..'٩' -> sb.append(('0'.code + (ch - '٠')).toChar())
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /** Removes all Unicode emojis & pictographs while strictly preserving Persian letters & ZWNJ (\u200C). */
    fun stripEmojis(input: String): String =
        EMOJI_AND_SYMBOL_REGEX.replace(input, " ")

    /** Removes URLs and web links (both with and without scheme). */
    fun stripLinks(input: String): String =
        URL_REGEX.replace(input, " ")

    /** Expands abbreviations and technical units into fluent spoken Persian. */
    fun expandUnits(input: String): String {
        var text = input
        // Handle dimension separator (e.g. 30×20 -> 30 در 20)
        text = DIMENSION_REGEX.replace(text) { m ->
            "${m.groupValues[1]} در ${m.groupValues[2]}"
        }
        // Percentages (both before and after numbers)
        text = text.replace(Regex("""([0-9۰-۹٠-٩])\s*[%٪]"""), "$1 درصد")
        text = text.replace(Regex("""[%٪]\s*([0-9۰-۹٠-٩])"""), "$1 درصد")
        // Currency variants
        text = text.replace(Regex("""(?<=[\s0-9۰-۹٠-٩])تومن(?=\s|$|[.,،؟!])"""), "تومان")
        text = text.replace(Regex("""(?i)([0-9۰-۹٠-٩]+(?:[,٬][0-9۰-۹٠-٩]{3})*)\s*(?:toman|tmn)\b"""), "$1 تومان")
        text = text.replace(Regex("""(?i)([0-9۰-۹٠-٩]+(?:[,٬][0-9۰-۹٠-٩]{3})*)\s*(?:irr|rial)\b"""), "$1 ریال")
        // Length / weight / time units (case-insensitive Latin + Persian short forms)
        text = text.replace(Regex("""(?i)([0-9۰-۹٠-٩]+(?:[.,٫][0-9۰-۹٠-٩]+)?)\s*cm\b"""), "$1 سانتی‌متر")
        text = text.replace(Regex("""(?i)([0-9۰-۹٠-٩]+(?:[.,٫][0-9۰-۹٠-٩]+)?)\s*mm\b"""), "$1 میلی‌متر")
        text = text.replace(Regex("""(?i)([0-9۰-۹٠-٩]+(?:[.,٫][0-9۰-۹٠-٩]+)?)\s*kg\b"""), "$1 کیلوگرم")
        text = text.replace(Regex("""(?i)([0-9۰-۹٠-٩]+(?:[.,٫][0-9۰-۹٠-٩]+)?)\s*(?:gr|gm|g)\b"""), "$1 گرم")
        text = text.replace(Regex("""(?i)([0-9۰-۹٠-٩]+(?:[.,٫][0-9۰-۹٠-٩]+)?)\s*m\b"""), "$1 متر")
        text = text.replace(Regex("""(?i)([0-9۰-۹٠-٩]+(?:[.,٫][0-9۰-۹٠-٩]+)?)\s*(?:hrs?|h)\b"""), "$1 ساعت")
        text = text.replace(Regex("""(?i)([0-9۰-۹٠-٩]+(?:[.,٫][0-9۰-۹٠-٩]+)?)\s*min\b"""), "$1 دقیقه")
        text = text.replace(Regex("""([0-9۰-۹٠-٩])\s*سانت(?=\s|$|[.,،؟!])"""), "$1 سانتی‌متر")
        text = text.replace(Regex("""([0-9۰-۹٠-٩])\s*کیلو(?=\s|$|[.,،؟!])"""), "$1 کیلوگرم")
        text = text.replace(Regex("""\bسانتی\s+متر\b"""), "سانتی‌متر")
        text = text.replace(Regex("""\bمیلی\s+متر\b"""), "میلی‌متر")
        return text
    }

    /** Converts a non-negative integer to natural Persian words (e.g., 4250000 -> "چهار میلیون و دویست و پنجاه هزار"). */
    fun numberToPersianWords(value: BigInteger): String {
        if (value == BigInteger.ZERO) return "صفر"
        if (value < BigInteger.ZERO) return "منفی ${numberToPersianWords(value.negate())}"

        val thousand = BigInteger.valueOf(1000L)
        val groups = mutableListOf<Int>()
        var remaining = value
        while (remaining > BigInteger.ZERO) {
            val (quotient, remainder) = remaining.divideAndRemainder(thousand)
            groups.add(remainder.toInt())
            remaining = quotient
        }

        if (groups.size > SCALES.size) {
            // Very long ID/card-like numbers (> 15 digits) should not become absurdly long; read digit by digit in Persian
            return value.toString().map { digitToWord(it) }.joinToString(" ")
        }

        val parts = mutableListOf<String>()
        for (i in groups.indices.reversed()) {
            val g = groups[i]
            if (g == 0) continue
            val groupWords = threeDigitsToWords(g)
            val scale = SCALES[i]
            val combined = when {
                scale.isEmpty() -> groupWords
                i == 1 && g == 1 -> "هزار" // "هزار" instead of "یک هزار" when standalone thousands
                else -> "$groupWords $scale"
            }
            parts.add(combined)
        }
        return parts.joinToString(" و ")
    }

    fun numberToPersianWords(value: Long): String = numberToPersianWords(BigInteger.valueOf(value))

    private fun threeDigitsToWords(n: Int): String {
        val h = n / 100
        val rem = n % 100
        val t = rem / 10
        val o = rem % 10
        val parts = mutableListOf<String>()
        if (h > 0) parts.add(HUNDREDS[h])
        if (rem in 10..19) {
            parts.add(TEENS[rem - 10])
        } else {
            if (t >= 2) parts.add(TENS[t])
            if (o > 0) parts.add(ONES[o])
        }
        return parts.joinToString(" و ")
    }

    private fun digitToWord(ch: Char): String = when (ch) {
        '0' -> "صفر"
        '1' -> "یک"
        '2' -> "دو"
        '3' -> "سه"
        '4' -> "چهار"
        '5' -> "پنج"
        '6' -> "شش"
        '7' -> "هفت"
        '8' -> "هشت"
        '9' -> "نه"
        else -> ""
    }

    /**
     * Full normalization pipeline executed BEFORE every TTS call:
     * 1) Strip URLs & links
     * 2) Strip all emojis (preserving Persian half-space \u200C) and markdown markers
     * 3) Expand units & dimensions (cm, mm, kg, g, %, ×, تومن)
     * 4) Normalize English/Arabic digits to Persian digits
     * 5) Convert prices and numeric values into fluent spoken Persian words
     * 6) Clean whitespace and punctuation spacing without truncating!
     */
    fun normalizeForTts(raw: String): String {
        if (raw.isBlank()) return ""
        var text = stripLinks(raw)
        text = stripEmojis(text)
        text = DECORATIVE_MARKERS_REGEX.replace(text, " ")
        text = expandUnits(text)
        text = englishDigitsToPersian(text)

        // Convert numbers (with optional thousand separators or decimals) into spoken Persian words
        text = NUMBER_WITH_OPTIONAL_UNIT_REGEX.replace(text) { match ->
            val intPartRaw = match.groupValues[1]
            val sep = match.groupValues[2]
            val fracPartRaw = match.groupValues[3]

            val intDigitsAscii = toAsciiDigits(intPartRaw).replace(",", "").replace("٬", "")
            val intVal = intDigitsAscii.toBigIntegerOrNull() ?: return@replace match.value

            // Preserve natural reading for phone-like 11-digit numbers starting with 09
            if (intDigitsAscii.length == 11 && intDigitsAscii.startsWith("09") && sep.isEmpty()) {
                return@replace intDigitsAscii.map { digitToWord(it) }.joinToString(" ")
            }

            // Convert normal numbers & prices up to 15 digits
            val intWords = numberToPersianWords(intVal)
            if (sep.isEmpty() || fracPartRaw.isEmpty()) {
                intWords
            } else {
                val fracAscii = toAsciiDigits(fracPartRaw)
                if (fracAscii == "5") {
                    "$intWords و نیم"
                } else {
                    val fracVal = fracAscii.toBigIntegerOrNull()
                    val fracWords = if (fracVal != null) numberToPersianWords(fracVal) else fracAscii
                    "$intWords ممیز $fracWords"
                }
            }
        }

        // Normalize Arabic Kaf/Yeh to standard Persian for clearer pronunciation
        text = text.replace('ي', 'ی').replace('ك', 'ک')

        // Clean repeated punctuation and extra whitespace while preserving sentence boundaries
        text = text
            .replace(Regex("""[ \t]+"""), " ")
            .replace(Regex("""\n{2,}"""), "\n")
            .replace(Regex("""\s+([.،؟!؛])"""), "$1")
            .replace(Regex("""([.،؟!؛])(?=[^\s\n])"""), "$1 ")
            .trim()

        return text
    }

    /**
     * Splits normalized Persian text strictly at sentence boundaries (or clause/word boundaries as last resort)
     * so NO voice message is ever truncated mid-sentence or mid-word.
     * Default budget ~550 chars corresponds to ~35–40 seconds of natural Persian speech.
     */
    fun splitAtSentenceBoundaries(
        normalizedText: String,
        maxChunkChars: Int = 550
    ): List<String> {
        val clean = normalizedText.trim()
        if (clean.isEmpty()) return emptyList()
        if (clean.length <= maxChunkChars) return listOf(clean)

        val sentences = SENTENCE_SPLIT_REGEX.split(clean)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val chunks = mutableListOf<String>()
        val current = StringBuilder()

        fun flushCurrent() {
            val built = current.toString().trim()
            if (built.isNotEmpty()) chunks.add(built)
            current.clear()
        }

        for (sentence in sentences) {
            if (sentence.length <= maxChunkChars) {
                val candidateLen = if (current.isEmpty()) sentence.length else current.length + 1 + sentence.length
                if (candidateLen <= maxChunkChars) {
                    if (current.isNotEmpty()) current.append(' ')
                    current.append(sentence)
                } else {
                    flushCurrent()
                    current.append(sentence)
                }
            } else {
                // Single sentence exceeds budget -> split on Persian comma/clause boundary, then word boundary (never mid-word)
                flushCurrent()
                val clauses = sentence.split(Regex("""(?<=،)\s+"""))
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                for (clause in clauses) {
                    if (clause.length <= maxChunkChars) {
                        val candidateLen = if (current.isEmpty()) clause.length else current.length + 1 + clause.length
                        if (candidateLen <= maxChunkChars) {
                            if (current.isNotEmpty()) current.append(' ')
                            current.append(clause)
                        } else {
                            flushCurrent()
                            current.append(clause)
                        }
                    } else {
                        flushCurrent()
                        val words = clause.split(Regex("""\s+""")).filter { it.isNotEmpty() }
                        for (word in words) {
                            val candidateLen = if (current.isEmpty()) word.length else current.length + 1 + word.length
                            if (candidateLen <= maxChunkChars || current.isEmpty()) {
                                if (current.isNotEmpty()) current.append(' ')
                                current.append(word)
                            } else {
                                flushCurrent()
                                current.append(word)
                            }
                        }
                    }
                }
                flushCurrent()
            }
        }
        flushCurrent()
        return chunks
    }
}
