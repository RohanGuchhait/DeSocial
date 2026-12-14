package com.opensource.desocial.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

data class BlockedChannel(
    val id: String,
    val display: String,
    val channelId: String = "",
    val handle: String = "",
    val name: String = "",
    val addedAt: Long = System.currentTimeMillis(),
)

data class BlockedVideo(
    val videoId: String,
    val title: String = "",
    val addedAt: Long = System.currentTimeMillis(),
)

data class BlockedTitle(
    val keyword: String,
    val addedAt: Long = System.currentTimeMillis(),
)

class ContentBlockerStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    fun getBlockedChannels(): List<BlockedChannel> {
        val raw = prefs.getString(KEY_BLOCKED_CHANNELS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    val display = obj.optString("display").trim()
                    if (id.isEmpty() && display.isEmpty()) continue
                    add(
                        BlockedChannel(
                            id = id.ifEmpty { display.lowercase() },
                            display = display.ifEmpty { id },
                            channelId = obj.optString("channelId").trim(),
                            handle = obj.optString("handle").trim(),
                            name = obj.optString("name").trim(),
                            addedAt = obj.optLong("addedAt", 0L),
                        ),
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addChannel(entry: BlockedChannel): Boolean {
        val current = getBlockedChannels().toMutableList()
        val key = entry.id.lowercase()
        val handleKey = entry.handle.lowercase()
        val cidKey = entry.channelId.lowercase()
        val displayKey = entry.display.lowercase()

        val exists = current.any { item ->
            item.id.equals(key, ignoreCase = true) ||
                (cidKey.isNotEmpty() && item.channelId.equals(cidKey, ignoreCase = true)) ||
                (handleKey.isNotEmpty() && item.handle.equals(handleKey, ignoreCase = true)) ||
                (displayKey.isNotEmpty() && item.display.equals(displayKey, ignoreCase = true))
        }
        if (exists) return false

        current.add(0, entry)
        saveChannels(current)
        return true
    }

    fun addChannelFromInput(rawInput: String): BlockedChannel? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null

        var channelId = ""
        var handle = ""
        var name = ""

        val urlChannelMatch = Regex("/channel/(UC[a-zA-Z0-9_-]{22})", RegexOption.IGNORE_CASE).find(trimmed)
        val urlHandleMatch = Regex("/@([a-zA-Z0-9_.-]+)").find(trimmed)

        when {
            urlChannelMatch != null -> channelId = urlChannelMatch.groupValues[1]
            urlHandleMatch != null -> handle = "@${urlHandleMatch.groupValues[1]}"
            trimmed.startsWith("UC") && trimmed.length == 24 -> channelId = trimmed
            trimmed.startsWith("@") -> handle = trimmed.split(Regex("[\\s/?#]"))[0]
            else -> {
                name = trimmed
                handle = "@${trimmed.lowercase().replace(Regex("\\s+"), "")}"
            }
        }

        val display = when {
            handle.isNotEmpty() -> handle
            channelId.isNotEmpty() -> channelId
            else -> name
        }
        val primaryId = channelId.ifEmpty { display.lowercase() }
        val entry = BlockedChannel(
            id = primaryId,
            display = display,
            channelId = channelId,
            handle = handle,
            name = name,
        )
        return if (addChannel(entry)) entry else null
    }

    fun removeChannel(id: String) {
        val updated = getBlockedChannels().filterNot { it.id.equals(id, ignoreCase = true) }
        saveChannels(updated)
    }

    fun clearChannels() {
        prefs.edit().remove(KEY_BLOCKED_CHANNELS).apply()
    }

    fun getBlockedVideos(): List<BlockedVideo> {
        val raw = prefs.getString(KEY_BLOCKED_VIDEOS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val videoId = obj.optString("videoId").trim()
                    if (videoId.length != 11) continue
                    add(
                        BlockedVideo(
                            videoId = videoId,
                            title = obj.optString("title").trim(),
                            addedAt = obj.optLong("addedAt", 0L),
                        ),
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addVideo(videoId: String, title: String = ""): Boolean {
        val id = extractVideoId(videoId) ?: return false
        val current = getBlockedVideos().toMutableList()
        if (current.any { it.videoId == id }) return false
        current.add(0, BlockedVideo(videoId = id, title = title.trim()))
        saveVideos(current)
        return true
    }

    fun removeVideo(videoId: String) {
        val updated = getBlockedVideos().filterNot { it.videoId == videoId }
        saveVideos(updated)
    }

    fun clearVideos() {
        prefs.edit().remove(KEY_BLOCKED_VIDEOS).apply()
    }

    fun getBlockedTitles(): List<BlockedTitle> {
        val raw = prefs.getString(KEY_BLOCKED_TITLES, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i)
                    if (obj != null) {
                        val keyword = obj.optString("keyword").trim()
                        if (keyword.isNotEmpty()) {
                            add(BlockedTitle(keyword = keyword, addedAt = obj.optLong("addedAt", 0L)))
                        }
                    } else {
                        val keyword = arr.optString(i).trim()
                        if (keyword.isNotEmpty()) {
                            add(BlockedTitle(keyword = keyword, addedAt = 0L))
                        }
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addTitleKeyword(rawKeyword: String): Boolean {
        val keyword = rawKeyword.trim()
        if (keyword.isEmpty()) return false
        val current = getBlockedTitles().toMutableList()
        if (current.any { it.keyword.equals(keyword, ignoreCase = true) }) return false
        current.add(0, BlockedTitle(keyword = keyword))
        saveTitles(current)
        return true
    }

    fun removeTitleKeyword(keyword: String) {
        val updated = getBlockedTitles().filterNot { it.keyword.equals(keyword, ignoreCase = true) }
        saveTitles(updated)
    }

    fun clearTitles() {
        prefs.edit().remove(KEY_BLOCKED_TITLES).apply()
    }

    fun buildConfigJson(enabled: Boolean): String {
        val channels = JSONArray()
        for (ch in getBlockedChannels()) {
            channels.put(
                JSONObject().apply {
                    put("id", ch.id)
                    put("display", ch.display)
                    put("channelId", ch.channelId)
                    put("handle", ch.handle)
                    put("name", ch.name)
                },
            )
        }
        val videos = JSONArray()
        for (v in getBlockedVideos()) {
            videos.put(
                JSONObject().apply {
                    put("videoId", v.videoId)
                    put("title", v.title)
                },
            )
        }
        val titles = JSONArray()
        for (entry in getBlockedTitles()) {
            titles.put(entry.keyword)
        }
        return JSONObject().apply {
            put("enabled", enabled)
            put("channels", channels)
            put("videos", videos)
            put("titles", titles)
        }.toString()
    }

    private fun saveChannels(list: List<BlockedChannel>) {
        val arr = JSONArray()
        for (item in list) {
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("display", item.display)
                    put("channelId", item.channelId)
                    put("handle", item.handle)
                    put("name", item.name)
                    put("addedAt", item.addedAt)
                },
            )
        }
        prefs.edit().putString(KEY_BLOCKED_CHANNELS, arr.toString()).apply()
    }

    private fun saveVideos(list: List<BlockedVideo>) {
        val arr = JSONArray()
        for (item in list) {
            arr.put(
                JSONObject().apply {
                    put("videoId", item.videoId)
                    put("title", item.title)
                    put("addedAt", item.addedAt)
                },
            )
        }
        prefs.edit().putString(KEY_BLOCKED_VIDEOS, arr.toString()).apply()
    }

    private fun saveTitles(list: List<BlockedTitle>) {
        val arr = JSONArray()
        for (item in list) {
            arr.put(
                JSONObject().apply {
                    put("keyword", item.keyword)
                    put("addedAt", item.addedAt)
                },
            )
        }
        prefs.edit().putString(KEY_BLOCKED_TITLES, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "desocial_content_blocker"
        private const val KEY_BLOCKED_CHANNELS = "blocked_channels"
        private const val KEY_BLOCKED_VIDEOS = "blocked_videos"
        private const val KEY_BLOCKED_TITLES = "blocked_titles"

        fun extractVideoId(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            val match = Regex("(?:[?&]v=|/watch\\?v=|/shorts/|/embed/|youtu\\.be/)([a-zA-Z0-9_-]{11})")
                .find(trimmed)
            if (match != null) return match.groupValues[1]
            if (Regex("^[a-zA-Z0-9_-]{11}$").matches(trimmed)) return trimmed
            return null
        }
    }
}
