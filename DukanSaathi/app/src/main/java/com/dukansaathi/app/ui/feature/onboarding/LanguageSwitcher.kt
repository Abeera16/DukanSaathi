package com.dukansaathi.app.ui.feature.onboarding

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.dukansaathi.app.domain.model.AppLanguage

/** Per-app language: Urdu or English. AppCompat persists it and recreates the activity. */
object LanguageSwitcher {
    fun current(): AppLanguage {
        val tag = AppCompatDelegate.getApplicationLocales().toLanguageTags()
        return if (tag.startsWith("ur")) AppLanguage.URDU else AppLanguage.ENGLISH
    }

    fun apply(lang: AppLanguage) {
        if (current() == lang && !AppCompatDelegate.getApplicationLocales().isEmpty) return
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(lang.tag))
    }
}
