package com.opensource.desocial.data

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewDatabase
import androidx.core.net.toUri
import com.opensource.desocial.model.Platform
import com.opensource.desocial.model.SupportedPlatforms

data class WebsiteDataItem(
    val platform: Platform,
    val isBuiltIn: Boolean,
)

object WebDataCleaner {

    private val platformDomains = mapOf(
        "youtube" to listOf("youtube.com", "youtu.be"),
        "instagram" to listOf("instagram.com"),
        "twitter" to listOf("x.com", "twitter.com"),
        "reddit" to listOf("reddit.com", "redd.it"),
    )

    private val platformCookieHosts = mapOf(
        "youtube" to listOf("youtube.com", "m.youtube.com", "www.youtube.com", "music.youtube.com", "youtu.be"),
        "instagram" to listOf("instagram.com", "www.instagram.com", "m.instagram.com", "i.instagram.com"),
        "twitter" to listOf("x.com", "www.x.com", "mobile.x.com", "twitter.com", "www.twitter.com", "mobile.twitter.com"),
        "reddit" to listOf("reddit.com", "www.reddit.com", "old.reddit.com", "m.reddit.com", "sh.reddit.com", "redd.it"),
    )

    private val allMainPlatformDomains: List<String> = platformDomains.values.flatten()

    fun isMainPlatformHost(host: String): Boolean {
        val normalized = host.lowercase().removePrefix("www.")
        return allMainPlatformDomains.any { root ->
            normalized == root || normalized.endsWith(".$root")
        }
    }

    fun loadWebsitesWithData(prefs: AppPrefs, onResult: (List<WebsiteDataItem>) -> Unit) {
        val visited = prefs.visitedOtherHosts
            .map { it.lowercase().removePrefix("www.") }
            .filter { it.isNotEmpty() }
            .toMutableSet()

        WebStorage.getInstance().getOrigins { origins ->
            val storageHosts = HashSet<String>()
            origins?.keys?.forEach { key ->
                val origin = key as? String ?: return@forEach
                val host = origin.toUri().host?.lowercase()?.removePrefix("www.") ?: return@forEach
                if (host.isNotEmpty()) {
                    storageHosts.add(host)
                }
            }

            val allKnownHosts = visited + storageHosts
            val items = mutableListOf<WebsiteDataItem>()
            val seenHosts = HashSet<String>()

            for (platform in SupportedPlatforms.all) {
                if (hasBuiltInPlatformData(platform, allKnownHosts)) {
                    seenHosts.add(platform.host.lowercase())
                    items.add(WebsiteDataItem(platform = platform, isBuiltIn = true))
                }
            }

            val customByHost = (prefs.getCustomPlatforms() + SupportedPlatforms.recommended)
                .associateBy { it.host.lowercase().removePrefix("www.") }

            val otherHosts = allKnownHosts
                .filterNot { isMainPlatformHost(it) }
                .toMutableSet()

            for (custom in prefs.getCustomPlatforms()) {
                val hostKey = custom.host.lowercase().removePrefix("www.")
                if (hostKey !in otherHosts && !isMainPlatformHost(hostKey) && hasHostCookies(hostKey)) {
                    otherHosts.add(hostKey)
                }
            }

            for (host in otherHosts.sorted()) {
                if (!seenHosts.add(host)) continue
                val existing = customByHost[host]
                val platform = existing ?: Platform(
                    id = "host_${host.replace('.', '_')}",
                    name = host.substringBefore('.').replaceFirstChar { it.uppercaseChar() },
                    host = host,
                    url = "https://$host",
                )
                items.add(WebsiteDataItem(platform = platform, isBuiltIn = false))
            }

            onResult(items)
        }
    }

    private fun hasBuiltInPlatformData(platform: Platform, knownHosts: Set<String>): Boolean {
        val rootDomains = platformDomains[platform.id] ?: listOf(platform.host)
        val hasKnownHost = knownHosts.any { host ->
            rootDomains.any { root -> host == root || host.endsWith(".$root") }
        }
        if (hasKnownHost) return true

        val cookieHosts = platformCookieHosts[platform.id] ?: listOf(platform.host, "www.${platform.host}")
        val cookieManager = CookieManager.getInstance()
        return cookieHosts.any { host ->
            !cookieManager.getCookie("https://$host").isNullOrBlank()
        }
    }

    private fun hasHostCookies(host: String): Boolean {
        val cookieManager = CookieManager.getInstance()
        return !cookieManager.getCookie("https://$host").isNullOrBlank() ||
            !cookieManager.getCookie("https://www.$host").isNullOrBlank()
    }

    fun clearHostData(host: String, prefs: AppPrefs, onComplete: () -> Unit) {
        val normalized = host.lowercase().removePrefix("www.")
        val candidateHosts = listOf(normalized, "www.$normalized").distinct()
        expireCookiesForHosts(candidateHosts, listOf(normalized))
        prefs.removeVisitedHost(normalized)

        val storage = WebStorage.getInstance()
        storage.getOrigins { origins ->
            origins?.keys?.forEach { key ->
                val origin = key as? String ?: return@forEach
                val originHost = origin.toUri().host?.lowercase()?.removePrefix("www.") ?: return@forEach
                if (originHost == normalized || originHost.endsWith(".$normalized")) {
                    storage.deleteOrigin(origin)
                }
            }
            onComplete()
        }
    }

    fun clearPlatformData(platform: Platform, prefs: AppPrefs, onComplete: () -> Unit) {
        val rootDomains = platformDomains[platform.id] ?: listOf(platform.host)
        val hosts = platformCookieHosts[platform.id] ?: listOf(platform.host, "www.${platform.host}")

        expireCookiesForHosts(hosts, rootDomains)
        for (visited in prefs.visitedOtherHosts) {
            val normalized = visited.lowercase().removePrefix("www.")
            if (rootDomains.any { root -> normalized == root || normalized.endsWith(".$root") }) {
                prefs.removeVisitedHost(normalized)
            }
        }

        val storage = WebStorage.getInstance()
        storage.getOrigins { origins ->
            origins?.keys?.forEach { key ->
                val origin = key as? String ?: return@forEach
                val host = origin.toUri().host?.lowercase() ?: return@forEach
                if (rootDomains.any { root -> host == root || host.endsWith(".$root") }) {
                    storage.deleteOrigin(origin)
                }
            }
            onComplete()
        }
    }

    fun clearAllWebsiteData(context: Context, onComplete: () -> Unit) {
        AppPrefs(context).clearVisitedOtherHosts()
        val cookieManager = CookieManager.getInstance()
        cookieManager.removeAllCookies {
            cookieManager.flush()
            WebStorage.getInstance().deleteAllData()
            WebViewDatabase.getInstance(context).clearHttpAuthUsernamePassword()
            WebView(context).apply {
                clearCache(true)
                clearHistory()
                clearFormData()
                destroy()
            }
            onComplete()
        }
    }

    private fun expireCookiesForHosts(hosts: List<String>, rootDomains: List<String>) {
        val cookieManager = CookieManager.getInstance()
        for (host in hosts) {
            val url = "https://$host"
            val rawCookies = cookieManager.getCookie(url) ?: continue
            val matchingRoot = rootDomains.firstOrNull { root -> host == root || host.endsWith(".$root") }
            val names = rawCookies.split(';')
                .map { it.substringBefore('=').trim() }
                .filter { it.isNotEmpty() }

            for (name in names) {
                // __Host- cookies reject a Domain attribute and require Secure; handle both variants.
                cookieManager.setCookie(url, "$name=; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Max-Age=0; Path=/")
                cookieManager.setCookie(url, "$name=; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Max-Age=0; Path=/; Secure")
                if (matchingRoot != null && !name.startsWith("__Host-")) {
                    cookieManager.setCookie(
                        url,
                        "$name=; Domain=.$matchingRoot; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Max-Age=0; Path=/",
                    )
                    cookieManager.setCookie(
                        url,
                        "$name=; Domain=.$matchingRoot; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Max-Age=0; Path=/; Secure",
                    )
                }
            }
        }
        cookieManager.flush()
    }
}
