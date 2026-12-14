package com.example.util

/**
 * Centralized feature toggles.
 *
 * Stage 11: Mini App support (`web_app`, `WebAppInfo`, `setChatMenuButton`, mini-app URL
 * settings, and mini-app backend sync) is temporarily disabled behind [MINI_APP_ENABLED] = false
 * without deleting existing code so it can be restored cleanly with a single flag flip.
 */
object FeatureFlags {
    const val MINI_APP_ENABLED: Boolean = false
}
