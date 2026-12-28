package com.smartscroll.statistics

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.smartscroll.detection.ContentType
import com.smartscroll.scrolling.ScrollEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.statisticsStore by preferencesDataStore(
    name = "statistics",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** Plain counters. Nothing about what was watched is stored. */
data class Statistics(
    val posts: Long = 0,
    val adsSkipped: Long = 0,
    val photos: Long = 0,
    val carousels: Long = 0,
    val videos: Long = 0,
    val activeMs: Long = 0,
) {
    operator fun plus(e: ScrollEvent): Statistics = when (e) {
        ScrollEvent.AdSkipped -> copy(adsSkipped = adsSkipped + 1)
        ScrollEvent.PhotoViewed -> copy(photos = photos + 1)
        is ScrollEvent.PostDetected -> copy(
            posts = posts + 1,
            carousels = carousels + if (e.type == ContentType.MULTI_IMAGE) 1 else 0,
            videos = videos + if (e.type == ContentType.VIDEO) 1 else 0,
        )
    }
}

class StatisticsRepository(context: Context) {
    private val store = context.applicationContext.statisticsStore

    val statistics: Flow<Statistics> = store.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }.map { p ->
        Statistics(p[POSTS] ?: 0, p[ADS] ?: 0, p[PHOTOS] ?: 0, p[CAROUSELS] ?: 0, p[VIDEOS] ?: 0, p[TIME] ?: 0)
    }

    /** Adds a batch of increments; callers batch to avoid a disk write per post. */
    suspend fun add(delta: Statistics) {
        if (delta == Statistics()) return
        store.edit { p ->
            fun inc(key: androidx.datastore.preferences.core.Preferences.Key<Long>, by: Long) { p[key] = (p[key] ?: 0) + by }
            inc(POSTS, delta.posts)
            inc(ADS, delta.adsSkipped)
            inc(PHOTOS, delta.photos)
            inc(CAROUSELS, delta.carousels)
            inc(VIDEOS, delta.videos)
            inc(TIME, delta.activeMs)
        }
    }

    suspend fun clear() {
        store.edit { it.clear() }
    }

    private companion object {
        val POSTS = longPreferencesKey("posts")
        val ADS = longPreferencesKey("ads_skipped")
        val PHOTOS = longPreferencesKey("photos")
        val CAROUSELS = longPreferencesKey("carousels")
        val VIDEOS = longPreferencesKey("videos")
        val TIME = longPreferencesKey("active_ms")
    }
}
