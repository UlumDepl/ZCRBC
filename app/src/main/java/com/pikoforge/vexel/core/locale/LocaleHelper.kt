package com.pikoforge.vexel.core.locale

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import com.pikoforge.vexel.data.SettingsStore
import com.pikoforge.vexel.data.SettingsStore.LanguageMode
import java.util.Locale

/**
 * Pengelola bahasa aplikasi tanpa dependensi androidx.appcompat:
 * - Android 13+ (API 33+): LocaleManager.setApplicationLocales(...)
 * - Android 8-12 (API 26-32): wrap attachBaseContext menggunakan createConfigurationContext
 */
object LocaleHelper {

    fun applyAppLocale(context: Context, mode: LanguageMode) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val lm = context.getSystemService(LocaleManager::class.java) ?: return
            val list = when (mode) {
                LanguageMode.SYSTEM -> LocaleList.getEmptyLocaleList()
                LanguageMode.ID -> LocaleList.forLanguageTags("id")
                LanguageMode.EN -> LocaleList.forLanguageTags("en")
            }
            runCatching { lm.applicationLocales = list }
        }
    }

    fun wrapContext(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return base
        }
        val prefs = base.getSharedPreferences(SettingsStore.PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString("language_mode", "system") ?: "system"
        val targetLocale: Locale = when (raw) {
            "id", "in" -> Locale.Builder().setLanguage("in").setRegion("ID").build()
            "en" -> Locale.ENGLISH
            else -> return base
        }
        Locale.setDefault(targetLocale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(targetLocale)
        return base.createConfigurationContext(config)
    }
}
