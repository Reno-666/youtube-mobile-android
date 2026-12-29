package com.youtubemobile.app.data.local

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.youtubemobile.app.domain.model.AppLanguage
import com.youtubemobile.app.domain.model.AppSettings
import com.youtubemobile.app.domain.model.ThemeMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

private val Context.appDataStore by preferencesDataStore(name = "youtube_mobile_preferences")

@Singleton
class AppPreferencesDataStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    val settingsFlow: Flow<AppSettings> = context.appDataStore.data.map { prefs ->
        val theme = prefs[KEY_THEME_MODE]?.let {
            runCatching { ThemeMode.valueOf(it) }.getOrNull()
        } ?: ThemeMode.DARK

        val defaultLang = if (Locale.getDefault().language.equals("en", ignoreCase = true)) {
            AppLanguage.ENGLISH
        } else {
            AppLanguage.VIETNAMESE
        }
        val language = prefs[KEY_LANGUAGE]?.let { tag ->
            AppLanguage.entries.firstOrNull { it.tag == tag }
        } ?: defaultLang

        AppSettings(
            themeMode = theme,
            dynamicColor = prefs[KEY_DYNAMIC_COLOR] ?: true,
            language = language,
            regionCode = prefs[KEY_REGION_CODE] ?: "VN",
            autoplayNext = prefs[KEY_AUTOPLAY_NEXT] ?: true,
            backgroundPlayForOpenStreams = prefs[KEY_BG_PLAY_OPEN] ?: true,
            preferredMaxQualityWifi = prefs[KEY_MAX_QUALITY_WIFI] ?: 2160,
            preferredMaxQualityCellular = prefs[KEY_MAX_QUALITY_CELLULAR] ?: 720,
            activeAccountEmail = prefs[KEY_ACTIVE_ACCOUNT]?.takeIf { it.isNotBlank() }
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.appDataStore.edit { it[KEY_THEME_MODE] = mode.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.appDataStore.edit { it[KEY_DYNAMIC_COLOR] = enabled }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.appDataStore.edit { it[KEY_LANGUAGE] = language.tag }
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language.tag))
    }

    suspend fun setRegionCode(regionCode: String) {
        val normalized = regionCode.trim().uppercase(Locale.US).take(2).ifBlank { "VN" }
        context.appDataStore.edit { it[KEY_REGION_CODE] = normalized }
    }

    suspend fun setAutoplayNext(enabled: Boolean) {
        context.appDataStore.edit { it[KEY_AUTOPLAY_NEXT] = enabled }
    }

    suspend fun setBackgroundPlayForOpenStreams(enabled: Boolean) {
        context.appDataStore.edit { it[KEY_BG_PLAY_OPEN] = enabled }
    }

    suspend fun setActiveAccountEmail(email: String?) {
        context.appDataStore.edit { prefs ->
            if (email.isNullOrBlank()) {
                prefs.remove(KEY_ACTIVE_ACCOUNT)
            } else {
                prefs[KEY_ACTIVE_ACCOUNT] = email
            }
        }
    }

    companion object {
        private val KEY_THEME_MODE: Preferences.Key<String> = stringPreferencesKey("theme_mode")
        private val KEY_DYNAMIC_COLOR: Preferences.Key<Boolean> = booleanPreferencesKey("dynamic_color")
        private val KEY_LANGUAGE: Preferences.Key<String> = stringPreferencesKey("app_language")
        private val KEY_REGION_CODE: Preferences.Key<String> = stringPreferencesKey("region_code")
        private val KEY_AUTOPLAY_NEXT: Preferences.Key<Boolean> = booleanPreferencesKey("autoplay_next")
        private val KEY_BG_PLAY_OPEN: Preferences.Key<Boolean> = booleanPreferencesKey("bg_play_open_streams")
        private val KEY_MAX_QUALITY_WIFI: Preferences.Key<Int> = intPreferencesKey("max_quality_wifi")
        private val KEY_MAX_QUALITY_CELLULAR: Preferences.Key<Int> = intPreferencesKey("max_quality_cellular")
        private val KEY_ACTIVE_ACCOUNT: Preferences.Key<String> = stringPreferencesKey("active_account_email")
    }
}
