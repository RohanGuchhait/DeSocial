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
    val hasManageButton: Boolean = false,
) {
    val hasTierToggle: Boolean get() = advanceCssAsset != null
}

data class ShieldFilterSection(
    @param:StringRes val titleRes: Int? = null,
    val filters: List<ShieldFilter>,
)

object ShieldFilters {

    private val byPlatform: Map<String, List<ShieldFilterSection>> = mapOf(
        "instagram" to listOf(
            ShieldFilterSection(
                titleRes = R.string.shield_section_features,
                filters = listOf(
                    ShieldFilter(
                        id = "ig_no_scroll",
                        titleRes = R.string.feature_no_scroll,
                        subtitleRes = R.string.feature_no_scroll_instagram_subtitle,
                        jsAsset = "filters/instagram/no_scroll.js",
                        runAtDocumentStart = true,
                    ),
                ),
            ),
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
            ShieldFilterSection(
                titleRes = R.string.shield_section_distractions,
                filters = listOf(
                    ShieldFilter(
                        id = "rd_remove_for_you",
                        titleRes = R.string.filter_remove_for_you,
                        cssAsset = "filters/reddit/remove_for_you.css",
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
                ),
            ),
        ),
        "twitter" to listOf(
            ShieldFilterSection(
                titleRes = R.string.shield_section_features,
                filters = listOf(
                    ShieldFilter(
                        id = "tw_no_scroll",
                        titleRes = R.string.feature_no_scroll,
                        subtitleRes = R.string.feature_no_scroll_twitter_subtitle,
                        jsAsset = "filters/twitter/no_scroll.js",
                        runAtDocumentStart = true,
                    ),
                ),
            ),
            ShieldFilterSection(
                titleRes = R.string.shield_section_distractions,
                filters = listOf(
                    ShieldFilter(
                        id = "tw_remove_engagement",
                        titleRes = R.string.filter_remove_engagement,
                        cssAsset = "filters/twitter/remove_engagement.css",
                    ),
                    ShieldFilter(
                        id = "tw_remove_threads",
                        titleRes = R.string.filter_remove_threads,
                        cssAsset = "filters/twitter/remove_threads.css",
                    ),
                ),
            ),
        ),
        "youtube" to listOf(
            ShieldFilterSection(
                titleRes = R.string.shield_section_features,
                filters = listOf(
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

    fun allCssAssets(): List<String> {
        val paths = LinkedHashSet<String>()
        for ((platformId, sections) in byPlatform) {
            for ((_, filters) in sections) {
                for ((_, _, _, cssAsset, advanceCssAsset) in filters) {
                    cssAsset?.let(paths::add)
                    advanceCssAsset?.let(paths::add)
                }
            }
            paths.add("filters/open_app_prompts/$platformId.css")
        }
        return paths.toList()
    }
}
