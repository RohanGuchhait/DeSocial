package com.opensource.desocial.model

object RecommendedFilters {

    val instagram = setOf(
        "ig_remove_reels",
        "ig_remove_stories",
        "ig_remove_suggestions",
        "ig_remove_engagement",
    )

    val reddit = setOf(
        "rd_remove_for_you",
        "rd_remove_suggestions",
        "rd_remove_games",
        "rd_remove_join",
    )

    val twitter = setOf(
        "tw_remove_engagement",
        "tw_remove_for_you",
        "tw_remove_threads",
    )

    val youtubeFeatures = setOf(
        "yt_content_blocker",
    )

    val youtubeDistractions = setOf(
        "yt_remove_shorts",
        "yt_remove_suggestions",
        "yt_remove_posts",
    )

    val youtubeCustomization = setOf(
        "yt_minimalist",
    )

    // Tiered filters default to Basic unless listed here.
    val advanceTiers = setOf<String>()

    private val allRecommended: Set<String> =
        instagram + reddit + twitter + youtubeFeatures + youtubeDistractions + youtubeCustomization

    fun isRecommended(filterId: String): Boolean = filterId in allRecommended

    fun isAdvanceRecommended(filterId: String): Boolean = filterId in advanceTiers
}
