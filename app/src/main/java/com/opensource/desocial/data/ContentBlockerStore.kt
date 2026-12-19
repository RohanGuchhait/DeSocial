package com.opensource.desocial.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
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

enum class BlockerSection {
    CHANNELS,
    VIDEOS,
    TITLES,
}

data class BlockerImportResult(
    val channelsAdded: Int,
    val videosAdded: Int,
    val titlesAdded: Int,
) {
    val totalAdded: Int get() = channelsAdded + videosAdded + titlesAdded
}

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
        val entry = parseChannelFromInput(rawInput) ?: return null
        return if (addChannel(entry)) entry else null
    }

    fun addChannelsFromInput(rawInputs: List<String>): Int {
        if (rawInputs.isEmpty()) return 0
        val current = getBlockedChannels().toMutableList()
        val ids = HashSet<String>(current.size * 2)
        val channelIds = HashSet<String>(current.size * 2)
        val handles = HashSet<String>(current.size * 2)
        val displays = HashSet<String>(current.size * 2)
        for (item in current) {
            ids.add(item.id.lowercase())
            if (item.channelId.isNotEmpty()) channelIds.add(item.channelId.lowercase())
            if (item.handle.isNotEmpty()) handles.add(item.handle.lowercase())
            if (item.display.isNotEmpty()) displays.add(item.display.lowercase())
        }

        val toAdd = ArrayList<BlockedChannel>()
        for (raw in rawInputs) {
            val entry = parseChannelFromInput(raw) ?: continue
            val key = entry.id.lowercase()
            val cidKey = entry.channelId.lowercase()
            val handleKey = entry.handle.lowercase()
            val displayKey = entry.display.lowercase()

            val exists = key in ids ||
                (cidKey.isNotEmpty() && cidKey in channelIds) ||
                (handleKey.isNotEmpty() && handleKey in handles) ||
                (displayKey.isNotEmpty() && displayKey in displays)
            if (exists) continue

            ids.add(key)
            if (cidKey.isNotEmpty()) channelIds.add(cidKey)
            if (handleKey.isNotEmpty()) handles.add(handleKey)
            if (displayKey.isNotEmpty()) displays.add(displayKey)
            toAdd.add(entry)
        }

        if (toAdd.isEmpty()) return 0
        current.addAll(0, toAdd.asReversed())
        saveChannels(current)
        return toAdd.size
    }

    private fun parseChannelFromInput(rawInput: String): BlockedChannel? {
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
        return BlockedChannel(
            id = primaryId,
            display = display,
            channelId = channelId,
            handle = handle,
            name = name,
        )
    }

    fun removeChannel(id: String) {
        val updated = getBlockedChannels().filterNot { it.id.equals(id, ignoreCase = true) }
        saveChannels(updated)
    }

    fun clearChannels() {
        prefs.edit { remove(KEY_BLOCKED_CHANNELS) }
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

    fun addVideos(rawInputs: List<String>): Pair<Int, Int> {
        if (rawInputs.isEmpty()) return 0 to 0
        val current = getBlockedVideos().toMutableList()
        val existing = current.mapTo(HashSet(current.size * 2)) { it.videoId }
        val toAdd = ArrayList<BlockedVideo>()
        var validCount = 0
        for (raw in rawInputs) {
            val id = extractVideoId(raw) ?: continue
            validCount++
            if (existing.add(id)) {
                toAdd.add(BlockedVideo(videoId = id))
            }
        }
        if (toAdd.isNotEmpty()) {
            current.addAll(0, toAdd.asReversed())
            saveVideos(current)
        }
        return validCount to toAdd.size
    }

    fun removeVideo(videoId: String) {
        val updated = getBlockedVideos().filterNot { it.videoId == videoId }
        saveVideos(updated)
    }

    fun clearVideos() {
        prefs.edit { remove(KEY_BLOCKED_VIDEOS) }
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

    fun addTitleKeywords(rawKeywords: List<String>): Int {
        if (rawKeywords.isEmpty()) return 0
        val current = getBlockedTitles().toMutableList()
        val existing = current.mapTo(HashSet(current.size * 2)) { it.keyword.lowercase() }
        val toAdd = ArrayList<BlockedTitle>()
        for (raw in rawKeywords) {
            val keyword = raw.trim()
            if (keyword.isEmpty()) continue
            if (existing.add(keyword.lowercase())) {
                toAdd.add(BlockedTitle(keyword = keyword))
            }
        }
        if (toAdd.isEmpty()) return 0
        current.addAll(0, toAdd.asReversed())
        saveTitles(current)
        return toAdd.size
    }

    fun removeTitleKeyword(keyword: String) {
        val updated = getBlockedTitles().filterNot { it.keyword.equals(keyword, ignoreCase = true) }
        saveTitles(updated)
    }

    fun clearTitles() {
        prefs.edit { remove(KEY_BLOCKED_TITLES) }
    }

    fun hasAnyBlockedEntries(): Boolean {
        return getBlockedChannels().isNotEmpty() ||
            getBlockedVideos().isNotEmpty() ||
            getBlockedTitles().isNotEmpty()
    }

    fun exportToText(): String {
        val channels = getBlockedChannels()
        val videos = getBlockedVideos()
        val titles = getBlockedTitles()
        return buildString {
            appendLine("[Channels]")
            for (ch in channels) {
                val value = ch.display.ifEmpty { ch.channelId.ifEmpty { ch.id } }
                if (value.isNotEmpty()) appendLine(value)
            }
            appendLine()
            appendLine("[Videos]")
            for (video in videos) {
                if (video.videoId.isNotEmpty()) appendLine(video.videoId)
            }
            appendLine()
            appendLine("[Titles]")
            for (title in titles) {
                if (title.keyword.isNotEmpty()) appendLine(title.keyword)
            }
        }
    }

    fun importFromText(text: String, fallbackSection: BlockerSection): BlockerImportResult {
        val channels = ArrayList<String>()
        val videos = ArrayList<String>()
        val titles = ArrayList<String>()

        var currentSection = fallbackSection
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            val header = parseSectionHeader(line)
            if (header != null) {
                currentSection = header
                continue
            }
            if (line.startsWith("#")) continue

            when (currentSection) {
                BlockerSection.CHANNELS -> channels.add(line)
                BlockerSection.VIDEOS -> videos.add(line)
                BlockerSection.TITLES -> titles.add(line)
            }
        }

        val channelsAdded = addChannelsFromInput(channels)
        val (_, videosAdded) = addVideos(videos)
        val titlesAdded = addTitleKeywords(titles)
        return BlockerImportResult(channelsAdded, videosAdded, titlesAdded)
    }

    private fun parseSectionHeader(line: String): BlockerSection? {
        val normalized = when {
            line.startsWith("[") && line.endsWith("]") -> line.substring(1, line.length - 1).trim()
            line.startsWith("#") -> line.trimStart('#').trim()
            else -> return null
        }.lowercase()
        return when (normalized) {
            "channels", "channel", "blocked channels" -> BlockerSection.CHANNELS
            "videos", "video", "blocked videos" -> BlockerSection.VIDEOS
            "titles", "title", "keywords", "blocked titles" -> BlockerSection.TITLES
            else -> null
        }
    }

    fun buildConfigJson(enabled: Boolean): String {
        val channels = JSONArray()
        for ((id, display, channelId, handle, name) in getBlockedChannels()) {
            channels.put(
                JSONObject().apply {
                    put("id", id)
                    put("display", display)
                    put("channelId", channelId)
                    put("handle", handle)
                    put("name", name)
                },
            )
        }
        val videos = JSONArray()
        for ((videoId, title) in getBlockedVideos()) {
            videos.put(
                JSONObject().apply {
                    put("videoId", videoId)
                    put("title", title)
                },
            )
        }
        val titles = JSONArray()
        for ((keyword) in getBlockedTitles()) {
            titles.put(keyword)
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
        for ((id, display, channelId, handle, name, addedAt) in list) {
            arr.put(
                JSONObject().apply {
                    put("id", id)
                    put("display", display)
                    put("channelId", channelId)
                    put("handle", handle)
                    put("name", name)
                    put("addedAt", addedAt)
                },
            )
        }
        prefs.edit { putString(KEY_BLOCKED_CHANNELS, arr.toString()) }
    }

    private fun saveVideos(list: List<BlockedVideo>) {
        val arr = JSONArray()
        for ((videoId, title, addedAt) in list) {
            arr.put(
                JSONObject().apply {
                    put("videoId", videoId)
                    put("title", title)
                    put("addedAt", addedAt)
                },
            )
        }
        prefs.edit { putString(KEY_BLOCKED_VIDEOS, arr.toString()) }
    }

    private fun saveTitles(list: List<BlockedTitle>) {
        val arr = JSONArray()
        for ((keyword, addedAt) in list) {
            arr.put(
                JSONObject().apply {
                    put("keyword", keyword)
                    put("addedAt", addedAt)
                },
            )
        }
        prefs.edit { putString(KEY_BLOCKED_TITLES, arr.toString()) }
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
