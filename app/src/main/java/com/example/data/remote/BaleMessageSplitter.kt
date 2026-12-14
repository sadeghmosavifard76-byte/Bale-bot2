package com.example.data.remote

/**
 * Splits long outgoing Bale messages (> [MAX_MESSAGE_LENGTH] characters) cleanly on
 * paragraph, line, sentence (Persian/English), or word boundaries so no message exceeds
 * Bale/Telegram's 4096-character limit and no UTF-16 surrogate pair (emoji) is split mid-character.
 */
object BaleMessageSplitter {

    const val MAX_MESSAGE_LENGTH: Int = 4096

    /**
     * Returns a non-empty list of chunks, each with length <= [maxChars].
     * If [text] already fits within [maxChars], returns `listOf(text)` unmodified.
     */
    fun split(text: String, maxChars: Int = MAX_MESSAGE_LENGTH): List<String> {
        require(maxChars >= 2) { "maxChars must be at least 2" }
        if (text.length <= maxChars) return listOf(text)

        val chunks = mutableListOf<String>()
        var remaining = text

        while (remaining.length > maxChars) {
            val splitPoint = findBestSplitIndex(remaining, maxChars)
            val rawChunk = remaining.substring(0, splitPoint)
            val cleanedChunk = rawChunk.trimEnd()
            if (cleanedChunk.isNotEmpty()) {
                chunks.add(cleanedChunk)
            } else {
                // Only whitespace existed before splitPoint; take raw slice up to maxChars safely
                val fallbackCut = safeCutIndex(remaining, maxChars)
                chunks.add(remaining.substring(0, fallbackCut))
                remaining = remaining.substring(fallbackCut)
                continue
            }
            remaining = remaining.substring(splitPoint).trimStart('\n', '\r', ' ', '\t')
        }

        if (remaining.isNotEmpty()) {
            chunks.add(remaining)
        }
        return if (chunks.isEmpty()) listOf(text.take(maxChars)) else chunks
    }

    private fun findBestSplitIndex(text: String, maxChars: Int): Int {
        val window = text.substring(0, maxChars)
        // Prefer keeping chunks reasonably full (>= 30% of maxChars) before falling back to lower-priority boundaries,
        // while still preferring paragraph/sentence breaks over mid-sentence word cuts.
        val minPreferred = (maxChars * 3) / 10

        // 1. Paragraph break ("\n\n")
        val paragraphBreak = findLastParagraphBreak(window, minPreferred)
            ?: findLastParagraphBreak(window, 1)
        if (paragraphBreak != null) return paragraphBreak

        // 2. Sentence boundary (Persian/English terminators followed by whitespace or at window end)
        val sentenceBreak = findLastSentenceBreak(window, text, minPreferred)
            ?: findLastSentenceBreak(window, text, 1)
        if (sentenceBreak != null) return sentenceBreak

        // 3. Single newline ("\n")
        val lineBreak = window.lastIndexOf('\n')
        if (lineBreak >= minPreferred) return lineBreak + 1
        if (lineBreak > 0) return lineBreak + 1

        // 4. Word boundary (space/tab)
        val wordBreak = findLastWhitespace(window)
        if (wordBreak > 0) return wordBreak

        // 5. Hard character cut (protecting UTF-16 surrogate pairs / emojis)
        return safeCutIndex(text, maxChars)
    }

    private fun findLastParagraphBreak(window: String, minIndex: Int): Int? {
        var searchFrom = window.length - 1
        while (searchFrom >= minIndex) {
            val idx = window.lastIndexOf("\n\n", searchFrom)
            if (idx < minIndex) return null
            // Consume all consecutive newlines at this paragraph break
            var end = idx + 2
            while (end < window.length && window[end] == '\n') {
                end++
            }
            if (idx > 0) return end
            searchFrom = idx - 1
        }
        return null
    }

    private fun findLastSentenceBreak(window: String, fullText: String, minIndex: Int): Int? {
        for (i in window.length - 1 downTo minIndex) {
            val ch = window[i]
            if (!isSentenceTerminator(ch)) continue

            // Next character in fullText right after the punctuation
            val nextIdx = i + 1
            val nextChar = if (nextIdx < fullText.length) fullText[nextIdx] else null

            // Avoid splitting decimals (e.g. 1.5) or URLs/domains (e.g. zarinp.al/shop) on '.'
            if (ch == '.') {
                val prevChar = if (i > 0) window[i - 1] else null
                if (prevChar != null && nextChar != null && !nextChar.isWhitespace()) {
                    continue
                }
            }

            // Require whitespace or end-of-text after sentence terminator, or closing quote/paren followed by whitespace
            if (nextChar == null || nextChar.isWhitespace()) {
                return nextIdx
            }
            if ((nextChar == '»' || nextChar == '"' || nextChar == ')' || nextChar == ']') &&
                nextIdx + 1 <= window.length
            ) {
                val afterClose = if (nextIdx + 1 < fullText.length) fullText[nextIdx + 1] else null
                if (afterClose == null || afterClose.isWhitespace()) {
                    return nextIdx + 1
                }
            }
        }
        return null
    }

    private fun isSentenceTerminator(ch: Char): Boolean =
        ch == '.' || ch == '؟' || ch == '?' || ch == '!' || ch == '…' || ch == '؛'

    private fun findLastWhitespace(window: String): Int {
        for (i in window.length - 1 downTo 1) {
            if (window[i].isWhitespace()) return i + 1
        }
        return -1
    }

    private fun safeCutIndex(text: String, maxChars: Int): Int {
        if (maxChars >= text.length) return text.length
        return if (maxChars > 1 && text[maxChars - 1].isHighSurrogate()) {
            maxChars - 1
        } else {
            maxChars
        }
    }
}
