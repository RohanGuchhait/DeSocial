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

    private val shieldHostAliases = mapOf(
        "youtube.com" to "youtube",
        "youtu.be" to "youtube",
        "instagram.com" to "instagram",
        "x.com" to "twitter",
        "twitter.com" to "twitter",
        "reddit.com" to "reddit",
        "redd.it" to "reddit",
    )

    private val commonSubdomains = setOf("www", "m", "mobile", "web", "open", "en", "old")

    fun findById(id: String?): Platform? = all.firstOrNull { it.id == id }

    fun isShieldSupported(id: String?): Boolean = all.any { it.id == id }

    fun findShieldByHost(host: String): Platform? {
        val normalized = normalizeHost(host) ?: return null
        val matchedId = shieldHostAliases.entries.firstOrNull { (root, _) ->
            normalized == root || normalized.endsWith(".$root")
        }?.value ?: return null
        return findById(matchedId)
    }

    fun normalizeHost(rawInput: String): String? {
        var value = rawInput.trim().lowercase()
        if (value.isEmpty() || value.any { it.isWhitespace() }) return null
        value = value.removePrefix("https://").removePrefix("http://")
        value = value.substringBefore('/').substringBefore('?').substringBefore('#')
        value = value.substringBefore(':')
        value = value.removePrefix("www.")
        if (value.isEmpty() || !value.contains('.') || value.contains("..")) return null

        val labels = value.split('.')
        if (labels.size < 2) return null
        val tld = labels.last()
        if (tld.length < 2 || !tld.all { it in 'a'..'z' }) return null

        for (label in labels) {
            if (label.isEmpty() || label.startsWith('-') || label.endsWith('-')) return null
            if (!label.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }) return null
        }
        return value
    }

    fun createCustomPlatform(rawInput: String): Platform? {
        val host = normalizeHost(rawInput) ?: return null
        return Platform(
            id = customIdForHost(host),
            name = displayNameForHost(host),
            host = host,
            url = "https://$host",
        )
    }

    fun customIdForHost(host: String): String = "custom_${host.replace('.', '_')}"

    private fun custom(name: String, host: String): Platform = Platform(
        id = customIdForHost(host),
        name = name,
        host = host,
        url = "https://$host",
    )

    private fun displayNameForHost(host: String): String {
        val labels = host.split('.')
        val core = if (labels.size > 2 && labels.first() in commonSubdomains) {
            labels[1]
        } else {
            labels.first()
        }
        return core.replaceFirstChar { it.uppercaseChar() }
    }
}
