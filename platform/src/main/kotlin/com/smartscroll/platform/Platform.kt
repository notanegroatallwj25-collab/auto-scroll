package com.smartscroll.platform

/** Short-video platforms SmartScroll knows how to drive. */
enum class Platform(val displayName: String, val packages: List<String>) {
    TIKTOK("TikTok", listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")),
    YOUTUBE_SHORTS("YouTube Shorts", listOf("com.google.android.youtube")),
    INSTAGRAM_REELS("Instagram Reels", listOf("com.instagram.android"));

    companion object {
        fun fromPackage(packageName: String?): Platform? =
            entries.firstOrNull { packageName in it.packages }
    }
}
