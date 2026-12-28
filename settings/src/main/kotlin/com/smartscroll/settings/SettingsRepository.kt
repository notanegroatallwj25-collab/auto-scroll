package com.smartscroll.settings

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.smartscroll.platform.Platform
import com.smartscroll.scrolling.VideoMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.settingsStore by preferencesDataStore(
    name = "settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

class SettingsRepository(context: Context) {
    private val store = context.applicationContext.settingsStore

    val settings: Flow<UserSettings> = store.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }.map(::read)

    suspend fun update(transform: (UserSettings) -> UserSettings) {
        store.edit { p ->
            val s = transform(read(p))
            p[PHOTO] = s.photoSeconds.coerceIn(UserSettings.SECONDS_RANGE)
            p[ADS] = s.skipAds
            p[CAROUSEL] = s.fastCarousel
            p[VIDEO_MODE] = s.videoMode.name
            p[VIDEO] = s.videoSeconds.coerceIn(UserSettings.SECONDS_RANGE)
            p[VIDEO_MAX] = s.videoMaxSeconds.coerceIn(UserSettings.SECONDS_RANGE)
            p[LIVE] = s.liveSeconds.coerceIn(UserSettings.SECONDS_RANGE)
            p[EXACT] = s.exactEndings
            p[UNSURE] = s.scrollWhenUnsure
            p[SPEED] = s.speed.name
            p[PLATFORMS] = s.platforms.map { it.name }.toSet()
            p[DISCLOSURE] = s.disclosureAccepted
        }
    }

    private fun read(p: Preferences): UserSettings {
        val d = UserSettings()
        return UserSettings(
            photoSeconds = p[PHOTO] ?: d.photoSeconds,
            skipAds = p[ADS] ?: d.skipAds,
            fastCarousel = p[CAROUSEL] ?: d.fastCarousel,
            videoMode = VideoMode.entries.firstOrNull { it.name == p[VIDEO_MODE] } ?: d.videoMode,
            videoSeconds = p[VIDEO] ?: d.videoSeconds,
            videoMaxSeconds = p[VIDEO_MAX] ?: d.videoMaxSeconds,
            liveSeconds = p[LIVE] ?: d.liveSeconds,
            exactEndings = p[EXACT] ?: d.exactEndings,
            scrollWhenUnsure = p[UNSURE] ?: d.scrollWhenUnsure,
            speed = ScrollSpeed.entries.firstOrNull { it.name == p[SPEED] } ?: d.speed,
            platforms = p[PLATFORMS]?.let { names -> Platform.entries.filter { it.name in names }.toSet() } ?: d.platforms,
            disclosureAccepted = p[DISCLOSURE] ?: d.disclosureAccepted,
        )
    }

    private companion object {
        val PHOTO = intPreferencesKey("photo_seconds")
        val ADS = booleanPreferencesKey("skip_ads")
        val CAROUSEL = booleanPreferencesKey("fast_carousel")
        val VIDEO_MODE = stringPreferencesKey("video_mode")
        val VIDEO = intPreferencesKey("video_seconds")
        val LIVE = intPreferencesKey("live_seconds")
        val VIDEO_MAX = intPreferencesKey("video_fallback_seconds")
        val EXACT = booleanPreferencesKey("exact_endings")
        val UNSURE = booleanPreferencesKey("scroll_when_unsure")
        val SPEED = stringPreferencesKey("speed")
        val PLATFORMS = stringSetPreferencesKey("platforms")
        val DISCLOSURE = booleanPreferencesKey("disclosure_accepted")
    }
}
