package com.opensource.desocial.model

data class Platform(
    val id: String,
    val name: String,
    val host: String,
    val url: String
)

object SupportedPlatforms {

    val all: List<Platform> = listOf(
        Platform(
            id = "youtube",
            name = "YouTube",
            host = "youtube.com",
            url = "https://m.youtube.com"
        ),
        Platform(
            id = "instagram",
            name = "Instagram",
            host = "instagram.com",
            url = "https://www.instagram.com"
        ),
        Platform(
            id = "twitter",
            name = "Twitter",
            host = "x.com",
            url = "https://x.com"
        ),
        Platform(
            id = "reddit",
            name = "Reddit",
            host = "reddit.com",
            url = "https://www.reddit.com"
        )
    )

    val recommended: List<Platform> = listOf(
        custom("Facebook", "facebook.com"),
        custom("Threads", "threads.net"),
        custom("Twitch", "twitch.tv"),
        custom("Pinterest", "pinterest.com"),
    )

    fun findById(id: String?): Platform? = all.firstOrNull { it.id == id }

    fun isShieldSupported(id: String?): Boolean = all.any { it.id == id }

    private fun custom(name: String, host: String): Platform = Platform(
        id = "custom_${host.replace('.', '_')}",
        name = name,
        host = host,
        url = "https://$host",
    )
}
