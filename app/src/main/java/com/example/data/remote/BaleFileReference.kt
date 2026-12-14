package com.example.data.remote

import com.example.util.BaleTokenValidator
import com.example.util.TokenValidationResult

/**
 * Token-free reference helpers for Bale media files (`photo`, `voice`, `receipt`, channel images).
 *
 * Security invariant:
 * - Room, JSON backups, HTML exports, and UI state MUST ONLY persist either:
 *   1. A clean relative Bale `file_path` (e.g., `photos/file_42.jpg`, `voice/note_9.ogg`), or
 *   2. A token-free `bale-file://id/<file_id>` reference (when `file_path` is not yet resolved), or
 *   3. A local app-internal file URI (`file://...`, `content://...`) or non-Bale public `https://` URL.
 * - Full download URLs (`https://tapi.bale.ai/file/bot<token>/<file_path>`) are NEVER persisted;
 *   they are constructed exclusively in memory at the exact moment of network download/display.
 */
object BaleFileReference {

    const val DEFAULT_BALE_BASE_URL = "https://tapi.bale.ai"
    const val SCHEME_PREFIX = "bale-file://"
    const val PATH_PREFIX = "bale-file://path/"
    const val ID_PREFIX = "bale-file://id/"

    private val BALE_TOKEN_URL_PATH_REGEX =
        Regex("/(?:file/)?bot[^/\\s?&#]+/([^\\s?#]+)", RegexOption.IGNORE_CASE)
    private val BALE_TOKEN_SEGMENT_REGEX =
        Regex("/(?:file/)?bot[^/\\s?&#]+", RegexOption.IGNORE_CASE)
    private val RAW_BOT_TOKEN_PREFIX_REGEX =
        Regex("\\bbot\\d{5,15}:[A-Za-z0-9_\\-]{8,}", RegexOption.IGNORE_CASE)
    private val RAW_TOKEN_REGEX =
        Regex("\\b\\d{5,15}:[A-Za-z0-9_\\-]{10,}\\b")

    /**
     * Wraps a Bale `file_id` into a token-free URI scheme that `BaleFileCoilFetcher`
     * and the on-demand audio player can resolve lazily at request time.
     */
    fun fileIdUri(fileId: String): String {
        val clean = fileId.trim()
        require(clean.isNotEmpty() && !containsBotToken(clean)) { "Invalid Bale file_id" }
        return "$ID_PREFIX$clean"
    }

    /**
     * Extracts the `file_id` from a `bale-file://id/<file_id>` URI, or null otherwise.
     */
    fun extractFileIdFromUri(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (!trimmed.startsWith(ID_PREFIX, ignoreCase = true)) return null
        val id = trimmed.substring(ID_PREFIX.length).trim()
        if (id.isEmpty() || containsBotToken(id) || id.any { it.isISOControl() || it.isWhitespace() }) {
            return null
        }
        return id
    }

    /**
     * Normalizes a relative Bale `file_path` (strips leading slashes, query/fragment,
     * blocks path traversal `..` and embedded bot tokens).
     */
    fun sanitizeFilePath(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return null
        val withoutQuery = trimmed.substringBefore("?").substringBefore("#").trimStart('/')
        if (withoutQuery.isBlank()) return null
        if (withoutQuery.contains("://") || withoutQuery.contains('\\')) return null
        if (withoutQuery.any { it.isISOControl() || it.isWhitespace() }) return null
        if (containsBotToken(withoutQuery)) return null
        val segments = withoutQuery.split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) return null
        return withoutQuery
    }

    /**
     * Strips `/file/bot<token>/` or `/bot<token>/` from any legacy Bale URL, returning ONLY the
     * clean relative `file_path`.
     *
     * Non-Bale values (local `file://`, `content://`, local absolute paths, clean `bale-file://` URIs,
     * already-clean relative paths, and normal public `https://` URLs without bot tokens) are preserved intact.
     * Any value containing a bot token with no recoverable file path returns `null`.
     */
    fun stripTokenToFilePath(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return null

        val urlMatch = BALE_TOKEN_URL_PATH_REGEX.find(trimmed)
        if (urlMatch != null) {
            return sanitizeFilePath(urlMatch.groupValues[1])
        }

        if (BALE_TOKEN_SEGMENT_REGEX.containsMatchIn(trimmed) ||
            RAW_BOT_TOKEN_PREFIX_REGEX.containsMatchIn(trimmed) ||
            RAW_TOKEN_REGEX.containsMatchIn(trimmed)
        ) {
            return null
        }

        if (trimmed.startsWith(PATH_PREFIX, ignoreCase = true)) {
            return sanitizeFilePath(trimmed.substring(PATH_PREFIX.length))
        }

        if (trimmed.startsWith(ID_PREFIX, ignoreCase = true)) {
            val fileId = extractFileIdFromUri(trimmed) ?: return null
            return "$ID_PREFIX$fileId"
        }

        return trimmed
    }

    /**
     * Returns true when [raw] represents a Bale media reference that should be resolved on-demand
     * (either `bale-file://...`, a clean relative Bale `file_path`, or a legacy `/bot<token>/<path>` URL).
     * Returns false for standard public URLs (`https://...`), local files (`file://`, `/data/...`),
     * and Android content/resource URIs.
     */
    fun isBaleFileReference(raw: String?): Boolean {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return false
        if (trimmed.startsWith(SCHEME_PREFIX, ignoreCase = true)) return true
        if (BALE_TOKEN_URL_PATH_REGEX.containsMatchIn(trimmed)) return true
        if (trimmed.startsWith("/") ||
            trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("file://", ignoreCase = true) ||
            trimmed.startsWith("content://", ignoreCase = true) ||
            trimmed.startsWith("android.resource://", ignoreCase = true) ||
            trimmed.startsWith("data:", ignoreCase = true) ||
            trimmed.contains("://")
        ) {
            return false
        }
        return sanitizeFilePath(trimmed) != null
    }

    /**
     * Extracts a clean relative `file_path` from a stored Bale reference (relative path,
     * `bale-file://path/...`, or legacy `/bot<token>/...` URL). Returns null for `bale-file://id/...`
     * or non-Bale references.
     */
    fun extractFilePath(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return null
        if (trimmed.startsWith(ID_PREFIX, ignoreCase = true)) return null
        if (trimmed.startsWith(PATH_PREFIX, ignoreCase = true)) {
            return sanitizeFilePath(trimmed.substring(PATH_PREFIX.length))
        }
        val urlMatch = BALE_TOKEN_URL_PATH_REGEX.find(trimmed)
        if (urlMatch != null) {
            return sanitizeFilePath(urlMatch.groupValues[1])
        }
        if (isBaleFileReference(trimmed)) {
            return sanitizeFilePath(trimmed)
        }
        return null
    }

    /**
     * Builds the full Bale file download URL exclusively in memory at fetch/download time.
     * NEVER persist the returned string in Room, files, preferences, backups, or exports.
     */
    fun buildDownloadUrl(
        token: String,
        filePath: String,
        baseUrl: String = DEFAULT_BALE_BASE_URL
    ): String? {
        val cleanPath = sanitizeFilePath(filePath) ?: return null
        val cleanToken = when (val check = BaleTokenValidator.validate(token)) {
            is TokenValidationResult.Valid -> check.sanitizedToken
            is TokenValidationResult.Invalid -> return null
        }
        return "${baseUrl.trimEnd('/')}/file/bot$cleanToken/$cleanPath"
    }

    /**
     * Returns true if [raw] contains any Bale bot token URL segment (`/bot<token>`)
     * or raw bot token pattern.
     */
    fun containsBotToken(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        return BALE_TOKEN_SEGMENT_REGEX.containsMatchIn(raw) ||
            RAW_BOT_TOKEN_PREFIX_REGEX.containsMatchIn(raw) ||
            RAW_TOKEN_REGEX.containsMatchIn(raw)
    }
}
