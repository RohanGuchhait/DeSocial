package com.opensource.desocial.model

import androidx.annotation.StringRes
import com.opensource.desocial.R

data class ShieldFilter(
    val id: String,
    @param:StringRes val titleRes: Int,
    @param:StringRes val subtitleRes: Int? = null,
    val cssAsset: String? = null,
    val advanceCssAsset: String? = null,
    val jsAsset: String? = null,
    val runAtDocumentStart: Boolean = false,
    val hasSpeedSelector: Boolean = false,
    val hasManageButton: Boolean = false,
) {
    val hasTierToggle: Boolean get() = advanceCssAsset != null
}

data class ShieldFilterSection(
    @param:StringRes val titleRes: Int? = null,
    val filters: List<ShieldFilter>,
)

object ShieldFilters {

    const val MIN_VIDEO_SPEED = 0.25f
    const val MAX_VIDEO_SPEED = 3.0f
    const val VIDEO_SPEED_STEP = 0.25f
    const val DEFAULT_VIDEO_SPEED = 2.0f

    fun videoSpeedFilterId(platformId: String): String = "${platformId}_video_speed_controller"

    fun formatSpeed(speed: Float): String {
        val quarterSteps = Math.round(speed * 4f)
        return when (quarterSteps % 4) {
            0 -> "${quarterSteps / 4}x"
            2 -> "${quarterSteps / 4}.5x"
            else -> "${quarterSteps / 4}.${(quarterSteps % 4) * 25}x"
        }
    }

    private fun featuresSection(
        platformId: String,
        extraFilters: List<ShieldFilter> = emptyList(),
    ) = ShieldFilterSection(
        titleRes = R.string.shield_section_features,
        filters = listOf(
            ShieldFilter(
                id = videoSpeedFilterId(platformId),
                titleRes = R.string.feature_video_speed_controller,
                subtitleRes = R.string.feature_video_speed_controller_subtitle,
                hasSpeedSelector = true,
            ),
        ) + extraFilters,
    )

    private val byPlatform: Map<String, List<ShieldFilterSection>> = mapOf(
        "instagram" to listOf(
            featuresSection("instagram"),
            ShieldFilterSection(
                titleRes = R.string.shield_section_distractions,
                filters = listOf(
                    ShieldFilter(
                        id = "ig_remove_reels",
                        titleRes = R.string.filter_remove_reels,
                        cssAsset = "filters/instagram/remove_reels.css",
                    ),
                    ShieldFilter(
                        id = "ig_remove_stories",
                        titleRes = R.string.filter_remove_stories,
                        cssAsset = "filters/instagram/remove_stories.css",
                    ),
                    ShieldFilter(
                        id = "ig_remove_suggestions",
                        titleRes = R.string.filter_remove_suggestions,
                        cssAsset = "filters/instagram/remove_suggestions.css",
                        jsAsset = "filters/instagram/remove_suggestions.js",
                        runAtDocumentStart = true,
                    ),
                    ShieldFilter(
                        id = "ig_remove_engagement",
                        titleRes = R.string.filter_remove_engagement,
                        cssAsset = "filters/instagram/remove_engagement.css",
                    ),
                    ShieldFilter(
                        id = "ig_remove_comments",
                        titleRes = R.string.filter_remove_comments,
                        cssAsset = "filters/instagram/remove_comments.css",
                    ),
                ),
            ),
        ),
        "reddit" to listOf(
            featuresSection("reddit"),
            ShieldFilterSection(
                titleRes = R.string.shield_section_distractions,
                filters = listOf(
                    ShieldFilter(
                        id = "rd_remove_engagement",
                        titleRes = R.string.filter_remove_engagement,
                        cssAsset = "filters/reddit/remove_engagement.css",
                    ),
                    ShieldFilter(
                        id = "rd_remove_suggestions",
                        titleRes = R.string.filter_remove_suggestions,
                        cssAsset = "filters/reddit/remove_suggestions.css",
                    ),
                    ShieldFilter(
                        id = "rd_remove_threads",
                        titleRes = R.string.filter_remove_threads,
                        cssAsset = "filters/reddit/remove_threads.css",
                    ),
                    ShieldFilter(
                        id = "rd_remove_games",
                        titleRes = R.string.filter_remove_games,
                        cssAsset = "filters/reddit/remove_games.css",
                    ),
                    ShieldFilter(
                        id = "rd_remove_join",
                        titleRes = R.string.filter_remove_join,
                        cssAsset = "filters/reddit/remove_join.css",
                    ),
                ),
            ),
        ),
        "twitter" to listOf(
            featuresSection("twitter"),
            ShieldFilterSection(
                titleRes = R.string.shield_section_distractions,
                filters = listOf(
                    ShieldFilter(
                        id = "tw_remove_engagement",
                        titleRes = R.string.filter_remove_engagement,
                        cssAsset = "filters/twitter/remove_engagement.css",
                    ),
                    ShieldFilter(
                        id = "tw_remove_for_you",
                        titleRes = R.string.filter_remove_for_you,
                        cssAsset = "filters/twitter/remove_for_you.css",
                    ),
                    ShieldFilter(
                        id = "tw_remove_suggestions",
                        titleRes = R.string.filter_remove_suggestions,
                        cssAsset = "filters/twitter/remove_suggestions.css",
                    ),
                    ShieldFilter(
                        id = "tw_remove_messages",
                        titleRes = R.string.filter_remove_messages,
                        cssAsset = "filters/twitter/remove_messages.css",
                    ),
                    ShieldFilter(
                        id = "tw_remove_notifications",
                        titleRes = R.string.filter_remove_notifications,
                        cssAsset = "filters/twitter/remove_notifications.css",
                    ),
                ),
            ),
        ),
        "youtube" to listOf(
            featuresSection(
                platformId = "youtube",
                extraFilters = listOf(
                    ShieldFilter(
                        id = "yt_content_blocker",
                        titleRes = R.string.feature_content_blocker,
                        subtitleRes = R.string.feature_content_blocker_subtitle,
                        jsAsset = "filters/youtube/features/content_blocker_inject.js",
                        runAtDocumentStart = true,
                        hasManageButton = true,
                    ),
                ),
            ),
            ShieldFilterSection(
                titleRes = R.string.shield_section_distractions,
                filters = listOf(
                    ShieldFilter(
                        id = "yt_remove_shorts",
                        titleRes = R.string.filter_remove_shorts,
                        cssAsset = "filters/youtube/distractions/remove_shorts.css",
                    ),
                    ShieldFilter(
                        id = "yt_remove_suggestions",
                        titleRes = R.string.filter_remove_suggestions,
                        cssAsset = "filters/youtube/distractions/remove_suggestions_basic.css",
                        advanceCssAsset = "filters/youtube/distractions/remove_suggestions_advance.css",
                    ),
                    ShieldFilter(
                        id = "yt_remove_search_suggestions",
                        titleRes = R.string.filter_remove_search_suggestions,
                        cssAsset = "filters/youtube/distractions/remove_search_suggestions.css",
                    ),
                    ShieldFilter(
                        id = "yt_remove_home_feed",
                        titleRes = R.string.filter_remove_home_feed,
                        cssAsset = "filters/youtube/distractions/remove_home_feed.css",
                    ),
                    ShieldFilter(
                        id = "yt_remove_posts",
                        titleRes = R.string.filter_remove_posts,
                        cssAsset = "filters/youtube/distractions/remove_posts.css",
                    ),
                    ShieldFilter(
                        id = "yt_remove_comments",
                        titleRes = R.string.filter_remove_comments,
                        cssAsset = "filters/youtube/distractions/remove_comments.css",
                    ),
                    ShieldFilter(
                        id = "yt_remove_thumbnail",
                        titleRes = R.string.filter_remove_thumbnail,
                        jsAsset = "filters/youtube/distractions/remove_thumbnail.js",
                    ),
                ),
            ),
            ShieldFilterSection(
                titleRes = R.string.shield_section_customization,
                filters = listOf(
                    ShieldFilter(
                        id = "yt_minimalist",
                        titleRes = R.string.filter_minimalist,
                        cssAsset = "filters/youtube/customization/minimalist_basic.css",
                        advanceCssAsset = "filters/youtube/customization/minimalist_advance.css",
                    ),
                    ShieldFilter(
                        id = "yt_channel_about",
                        titleRes = R.string.filter_channel_about,
                        cssAsset = "filters/youtube/customization/channel_about.css",
                    ),
                    ShieldFilter(
                        id = "yt_channel_banner",
                        titleRes = R.string.filter_channel_banner,
                        cssAsset = "filters/youtube/customization/channel_banner.css",
                    ),
                    ShieldFilter(
                        id = "yt_previous_next_play",
                        titleRes = R.string.filter_previous_next_play,
                        cssAsset = "filters/youtube/customization/previous_next_play.css",
                    ),
                    ShieldFilter(
                        id = "yt_autoplay",
                        titleRes = R.string.filter_autoplay,
                        cssAsset = "filters/youtube/customization/autoplay.css",
                    ),
                ),
            ),
        ),
    )

    fun sectionsFor(platformId: String): List<ShieldFilterSection> =
        byPlatform[platformId].orEmpty()
}
