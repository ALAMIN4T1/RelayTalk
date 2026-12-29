package com.example.core

import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import java.util.Locale

/**
 * Wraps an Android Context with a specific app locale (English or Bangla) so Compose
 * `stringResource(...)` calls update instantaneously without changing the device language.
 *
 * Uses a ContextWrapper delegating back to `base` so Activity ownership, `startActivity(...)`,
 * `LocalActivityResultRegistryOwner`, and `LocalOnBackPressedDispatcherOwner` stay intact.
 */
object LocaleManager {
    fun buildConfiguration(base: Context, languageCode: String): Configuration {
        val lang = AppLanguage.fromCode(languageCode).code
        val locale = Locale.forLanguageTag(lang)
        Locale.setDefault(locale)
        return Configuration(base.resources.configuration).apply {
            setLocale(locale)
            setLayoutDirection(locale)
        }
    }

    fun wrapContext(base: Context, languageCode: String): Context {
        val config = buildConfiguration(base, languageCode)
        val localized = base.createConfigurationContext(config)
        return object : ContextWrapper(base) {
            override fun getResources(): Resources = localized.resources
            override fun getAssets(): AssetManager = localized.assets
        }
    }
}
