package com.opensource.desocial.data

import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewDatabase
import com.opensource.desocial.model.Platform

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

    fun loadOtherWebsiteHosts(prefs: AppPrefs, onResult: (List<String>) -> Unit) {
        val hosts = prefs.visitedOtherHosts
            .filterNot { isMainPlatformHost(it) }
            .toMutableSet()

        WebStorage.getInstance().getOrigins { origins ->
            origins?.keys?.forEach { key ->
                val origin = key as? String ?: return@forEach
                val host = Uri.parse(origin).host?.lowercase()?.removePrefix("www.") ?: return@forEach
                if (host.isNotEmpty() && !isMainPlatformHost(host)) {
                    hosts.add(host)
                }
            }
            onResult(hosts.sorted())
        }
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
                val originHost = Uri.parse(origin).host?.lowercase()?.removePrefix("www.") ?: return@forEach
                if (originHost == normalized || originHost.endsWith(".$normalized")) {
                    storage.deleteOrigin(origin)
                }
            }
            onComplete()
        }
    }

    fun clearPlatformData(platform: Platform, onComplete: () -> Unit) {
        val rootDomains = platformDomains[platform.id] ?: listOf(platform.host)
        val hosts = platformCookieHosts[platform.id] ?: listOf(platform.host, "www.${platform.host}")

        expireCookiesForHosts(hosts, rootDomains)

        val storage = WebStorage.getInstance()
        storage.getOrigins { origins ->
            origins?.keys?.forEach { key ->
                val origin = key as? String ?: return@forEach
                val host = Uri.parse(origin).host?.lowercase() ?: return@forEach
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
