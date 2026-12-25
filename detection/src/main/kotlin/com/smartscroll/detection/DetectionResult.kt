package com.smartscroll.detection

enum class ContentType { SINGLE_IMAGE, MULTI_IMAGE, VIDEO, ADVERTISEMENT, LOADING, UNKNOWN }

/**
 * @property type what the post is; [ContentType.UNKNOWN] whenever the evidence is weak or contradictory
 * @property confidence 0..100
 * @property mediaType the underlying media, still filled in when [type] is ADVERTISEMENT
 * @property adScore ad evidence, reported even when it is too weak to call the post an ad
 * @property postId increases every time a different post appears
 * @property reasons content-free explanation of the decision
 */
data class DetectionResult(
    val type: ContentType,
    val confidence: Int,
    val postId: Long,
    val mediaType: ContentType = type,
    val mediaConfidence: Int = confidence,
    val adScore: Int = 0,
    val reasons: List<String> = emptyList(),
)
