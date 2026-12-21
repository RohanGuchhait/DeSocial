package com.opensource.desocial.data

import android.content.Context
import androidx.core.content.edit
import com.opensource.desocial.model.Platform
import com.opensource.desocial.model.RecommendedFilters
import com.opensource.desocial.model.SupportedPlatforms
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

data class ExcludedChannel(
    val id: String,
    val display: String,
    val channelId: String = "",
    val handle: String = "",
    val name: String = "",
)

data class AddExcludedChannelsResult(
    val addedCount: Int,
    val hitLimit: Boolean = false,
    val locked: Boolean = false,
)

enum class WebsiteThemeMode(val key: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromKey(key: String?): WebsiteThemeMode =
            entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

enum class PauseMode(val key: String, val durationHours: Int) {
    ON("on", 0),
    PAUSE_24H("24h", 24),
    PAUSE_7D("7d", 24 * 7);

    companion object {
        fun fromKey(key: String?): PauseMode =
            entries.firstOrNull { it.key == key } ?: ON
    }
}

class AppPrefs(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun registerListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    var websiteThemeMode: WebsiteThemeMode
        get() = WebsiteThemeMode.fromKey(prefs.getString(KEY_THEME, WebsiteThemeMode.SYSTEM.key))
        set(value) {
            prefs.edit { putString(KEY_THEME, value.key) }
        }

    var enabledPlatformIds: Set<String>
        get() = prefs.getStringSet(KEY_ENABLED_PLATFORMS, emptySet())?.toSet() ?: emptySet()
        set(value) {
            prefs.edit { putStringSet(KEY_ENABLED_PLATFORMS, value) }
        }

    fun setPlatformEnabled(platformId: String, enabled: Boolean) {
        val updated = enabledPlatformIds.toMutableSet()
        if (enabled) updated.add(platformId) else updated.remove(platformId)
        enabledPlatformIds = updated
    }

    fun getCustomPlatforms(): List<Platform> {
        val raw = prefs.getString(KEY_CUSTOM_PLATFORMS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    val name = obj.optString("name").trim()
                    val host = obj.optString("host").trim()
                    val url = obj.optString("url").trim()
                    if (id.isEmpty() || host.isEmpty()) continue
                    add(
                        Platform(
                            id = id,
                            name = name.ifEmpty { host },
                            host = host,
                            url = url.ifEmpty { "https://$host" },
                        ),
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addCustomPlatform(platform: Platform) {
        val current = getCustomPlatforms().toMutableList()
        if (current.none { it.id == platform.id || it.host.equals(platform.host, ignoreCase = true) }) {
            current.add(platform)
            saveCustomPlatforms(current)
        }
        setPlatformEnabled(platform.id, true)
    }

    fun removeCustomPlatform(platformId: String) {
        val updated = getCustomPlatforms().filterNot { it.id == platformId }
        saveCustomPlatforms(updated)
        setPlatformEnabled(platformId, false)
    }

    fun getAllAvailablePlatforms(): List<Platform> {
        return SupportedPlatforms.all + getCustomPlatforms()
    }

    fun findPlatformById(id: String?): Platform? {
        if (id.isNullOrBlank()) return null
        return SupportedPlatforms.findById(id) ?: getCustomPlatforms().firstOrNull { it.id == id }
    }

    private fun saveCustomPlatforms(list: List<Platform>) {
        val arr = JSONArray()
        for (platform in list) {
            arr.put(
                JSONObject().apply {
                    put("id", platform.id)
                    put("name", platform.name)
                    put("host", platform.host)
                    put("url", platform.url)
                },
            )
        }
        prefs.edit { putString(KEY_CUSTOM_PLATFORMS, arr.toString()) }
    }

    fun isFilterEnabled(filterId: String): Boolean {
        return prefs.getBoolean(
            "$KEY_SHIELD_ENABLED_PREFIX$filterId",
            RecommendedFilters.isRecommended(filterId),
        )
    }

    fun setFilterEnabled(filterId: String, enabled: Boolean) {
        prefs.edit { putBoolean("$KEY_SHIELD_ENABLED_PREFIX$filterId", enabled) }
    }

    fun isFilterAdvance(filterId: String): Boolean {
        return prefs.getBoolean(
            "$KEY_SHIELD_ADVANCE_PREFIX$filterId",
            RecommendedFilters.isAdvanceRecommended(filterId),
        )
    }

    fun setFilterAdvance(filterId: String, advance: Boolean) {
        prefs.edit { putBoolean("$KEY_SHIELD_ADVANCE_PREFIX$filterId", advance) }
    }

    var videoSpeedEnabled: Boolean
        get() = prefs.getBoolean(KEY_VIDEO_SPEED_ENABLED, false)
        set(value) {
            prefs.edit { putBoolean(KEY_VIDEO_SPEED_ENABLED, value) }
        }

    var videoSpeed: Float
        get() = prefs.getFloat(KEY_VIDEO_SPEED, DEFAULT_VIDEO_SPEED)
            .coerceIn(MIN_VIDEO_SPEED, MAX_VIDEO_SPEED)
        set(value) {
            prefs.edit { putFloat(KEY_VIDEO_SPEED, value.coerceIn(MIN_VIDEO_SPEED, MAX_VIDEO_SPEED)) }
        }

    fun getExcludedChannels(): List<ExcludedChannel> {
        val raw = prefs.getString(KEY_EXCLUDED_CHANNELS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    val display = obj.optString("display").trim()
                    if (id.isEmpty() && display.isEmpty()) continue
                    add(
                        ExcludedChannel(
                            id = id.ifEmpty { display.lowercase() },
                            display = display.ifEmpty { id },
                            channelId = obj.optString("channelId").trim(),
                            handle = obj.optString("handle").trim(),
                            name = obj.optString("name").trim(),
                        ),
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addExcludedChannels(rawInputs: List<String>): AddExcludedChannelsResult {
        if (isInCooldown()) return AddExcludedChannelsResult(addedCount = 0, locked = true)
        if (rawInputs.isEmpty()) return AddExcludedChannelsResult(addedCount = 0)

        val current = getExcludedChannels().toMutableList()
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

        val toAdd = ArrayList<ExcludedChannel>()
        var hitLimit = false
        for (raw in rawInputs) {
            val entry = parseExcludedChannel(raw) ?: continue
            val key = entry.id.lowercase()
            val cidKey = entry.channelId.lowercase()
            val handleKey = entry.handle.lowercase()
            val displayKey = entry.display.lowercase()

            val exists = key in ids ||
                (cidKey.isNotEmpty() && cidKey in channelIds) ||
                (handleKey.isNotEmpty() && handleKey in handles) ||
                (displayKey.isNotEmpty() && displayKey in displays)
            if (exists) continue

            if (current.size + toAdd.size >= maxExcludedChannels) {
                hitLimit = true
                break
            }

            ids.add(key)
            if (cidKey.isNotEmpty()) channelIds.add(cidKey)
            if (handleKey.isNotEmpty()) handles.add(handleKey)
            if (displayKey.isNotEmpty()) displays.add(displayKey)
            toAdd.add(entry)
        }

        if (toAdd.isNotEmpty()) {
            current.addAll(0, toAdd.asReversed())
            saveExcludedChannels(current)
        }
        return AddExcludedChannelsResult(addedCount = toAdd.size, hitLimit = hitLimit)
    }

    fun removeExcludedChannel(id: String) {
        if (isInCooldown()) return
        val updated = getExcludedChannels().filterNot { it.id.equals(id, ignoreCase = true) }
        saveExcludedChannels(updated)
    }

    fun isChannelExcluded(channelId: String, handle: String, name: String): Boolean {
        val excluded = getExcludedChannels().take(maxExcludedChannels)
        if (excluded.isEmpty()) return false
        val cid = channelId.trim().lowercase()
        val normalizedHandle = normalizeHandle(handle)
        val trimmedName = name.trim().lowercase()
        val nameAsHandle = if (trimmedName.isNotEmpty()) {
            "@${trimmedName.replace(Regex("\\s+"), "")}"
        } else {
            ""
        }

        return excluded.any { item ->
            val itemCid = item.channelId.lowercase()
            val itemHandle = normalizeHandle(item.handle)
            val itemName = item.name.lowercase()
            val itemDisplay = item.display.lowercase()

            (cid.isNotEmpty() && (itemCid == cid || item.id.lowercase() == cid)) ||
                (normalizedHandle.isNotEmpty() && (itemHandle == normalizedHandle || itemDisplay == normalizedHandle)) ||
                (trimmedName.isNotEmpty() && (itemName == trimmedName || itemDisplay == trimmedName)) ||
                (nameAsHandle.isNotEmpty() && itemHandle == nameAsHandle)
        }
    }

    private fun saveExcludedChannels(list: List<ExcludedChannel>) {
        val arr = JSONArray()
        for ((id, display, channelId, handle, name) in list) {
            arr.put(
                JSONObject().apply {
                    put("id", id)
                    put("display", display)
                    put("channelId", channelId)
                    put("handle", handle)
                    put("name", name)
                },
            )
        }
        prefs.edit { putString(KEY_EXCLUDED_CHANNELS, arr.toString()) }
    }

    private fun parseExcludedChannel(rawInput: String): ExcludedChannel? {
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
        if (display.isEmpty()) return null
        val primaryId = channelId.ifEmpty { display.lowercase() }
        return ExcludedChannel(
            id = primaryId,
            display = display,
            channelId = channelId,
            handle = handle,
            name = name,
        )
    }

    private fun normalizeHandle(raw: String): String {
        val trimmed = raw.trim().lowercase()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("@")) trimmed else "@$trimmed"
    }

    var developerMode: Boolean
        get() = prefs.getBoolean(KEY_DEVELOPER_MODE, false)
        set(value) {
            prefs.edit { putBoolean(KEY_DEVELOPER_MODE, value) }
        }

    var clearSync: Boolean
        get() = prefs.getBoolean(KEY_CLEAR_SYNC, false)
        set(value) {
            prefs.edit { putBoolean(KEY_CLEAR_SYNC, value) }
        }

    var hideOpenInAppPrompts: Boolean
        get() = prefs.getBoolean(KEY_HIDE_OPEN_IN_APP_PROMPTS, true)
        set(value) {
            prefs.edit { putBoolean(KEY_HIDE_OPEN_IN_APP_PROMPTS, value) }
        }

    fun getShortcutPinAttempts(platformId: String): Int {
        return prefs.getInt("$KEY_SHORTCUT_ATTEMPTS_PREFIX$platformId", 0)
    }

    fun incrementShortcutPinAttempts(platformId: String): Int {
        val next = getShortcutPinAttempts(platformId) + 1
        prefs.edit { putInt("$KEY_SHORTCUT_ATTEMPTS_PREFIX$platformId", next) }
        return next
    }

    fun clearShortcutPinAttempts(platformId: String) {
        prefs.edit { remove("$KEY_SHORTCUT_ATTEMPTS_PREFIX$platformId") }
    }

    var guideDoneManage: Boolean
        get() = prefs.getBoolean(KEY_GUIDE_DONE_MANAGE, false)
        set(value) {
            prefs.edit { putBoolean(KEY_GUIDE_DONE_MANAGE, value) }
        }

    var guideDoneShield: Boolean
        get() = prefs.getBoolean(KEY_GUIDE_DONE_SHIELD, false)
        set(value) {
            prefs.edit { putBoolean(KEY_GUIDE_DONE_SHIELD, value) }
        }

    var guideDoneHome: Boolean
        get() = prefs.getBoolean(KEY_GUIDE_DONE_HOME, false)
        set(value) {
            prefs.edit { putBoolean(KEY_GUIDE_DONE_HOME, value) }
        }

    var guideAutoSwiped: Boolean
        get() = prefs.getBoolean(KEY_GUIDE_AUTO_SWIPED, false)
        set(value) {
            prefs.edit { putBoolean(KEY_GUIDE_AUTO_SWIPED, value) }
        }

    fun isQuickGuideCompleted(): Boolean =
        guideDoneManage && guideDoneShield && guideDoneHome

    fun resetQuickGuide() {
        prefs.edit {
            putBoolean(KEY_GUIDE_DONE_MANAGE, false)
            putBoolean(KEY_GUIDE_DONE_SHIELD, false)
            putBoolean(KEY_GUIDE_DONE_HOME, false)
            putBoolean(KEY_GUIDE_AUTO_SWIPED, false)
            remove(KEY_GUIDE_FIRST_SHOWN_MS)
        }
    }

    fun dismissQuickGuide() {
        prefs.edit {
            putBoolean(KEY_GUIDE_DONE_MANAGE, true)
            putBoolean(KEY_GUIDE_DONE_SHIELD, true)
            putBoolean(KEY_GUIDE_DONE_HOME, true)
        }
    }

    fun isQuickGuideActive(): Boolean {
        if (isQuickGuideCompleted()) return false
        val firstShown = prefs.getLong(KEY_GUIDE_FIRST_SHOWN_MS, 0L)
        return firstShown == 0L || (System.currentTimeMillis() - firstShown) < GUIDE_DURATION_MS
    }

    fun shouldShowQuickGuide(): Boolean {
        if (isQuickGuideCompleted()) return false
        val now = System.currentTimeMillis()
        val firstShown = prefs.getLong(KEY_GUIDE_FIRST_SHOWN_MS, 0L)
        if (firstShown == 0L) {
            prefs.edit { putLong(KEY_GUIDE_FIRST_SHOWN_MS, now) }
            return true
        }
        return (now - firstShown) < GUIDE_DURATION_MS
    }

    val visitedOtherHosts: Set<String>
        get() = prefs.getStringSet(KEY_VISITED_OTHER_HOSTS, emptySet())?.toSet() ?: emptySet()

    fun recordVisitedHost(host: String) {
        val normalized = host.lowercase().removePrefix("www.").trim()
        if (normalized.isEmpty()) return
        val current = visitedOtherHosts
        if (normalized in current) return
        prefs.edit { putStringSet(KEY_VISITED_OTHER_HOSTS, current + normalized) }
    }

    fun removeVisitedHost(host: String) {
        val normalized = host.lowercase().removePrefix("www.").trim()
        val updated = visitedOtherHosts - normalized
        prefs.edit { putStringSet(KEY_VISITED_OTHER_HOSTS, updated) }
    }

    fun clearVisitedOtherHosts() {
        prefs.edit { remove(KEY_VISITED_OTHER_HOSTS) }
    }

    val isTestMode: Boolean
        get() = prefs.getBoolean(KEY_TEST_TIMER_ENABLED, false)

    fun setTestMode(enabled: Boolean, nowMs: Long = trustedNowMs()) {
        if (enabled) {
            // Sync real timer recovery before entering test mode so its remaining time is preserved.
            if (!isTestMode) {
                syncAutoRecovery(nowMs)
            }
            prefs.edit {
                putBoolean(KEY_TEST_TIMER_ENABLED, true)
                putInt(KEY_TEST_REMAINING_SECONDS, TEST_LIMIT_SECONDS)
                putLong(KEY_TEST_COOLDOWN_END_MS, 0L)
                putLong(KEY_TEST_LAST_RECOVERY_MS, nowMs)
                putLong(KEY_TEST_RECOVERY_REMAINDER_MS, 0L)
            }
        } else {
            prefs.edit {
                putBoolean(KEY_TEST_TIMER_ENABLED, false)
                putLong(KEY_TEST_COOLDOWN_END_MS, 0L)
                putLong(KEY_LAST_RECOVERY_MS, nowMs)
                putLong(KEY_RECOVERY_REMAINDER_MS, 0L)
            }
        }
    }

    private val activeRemainingKey: String
        get() = if (isTestMode) KEY_TEST_REMAINING_SECONDS else KEY_REMAINING_SECONDS

    private val activeCooldownKey: String
        get() = if (isTestMode) KEY_TEST_COOLDOWN_END_MS else KEY_COOLDOWN_END_MS

    private val activeLastRecoveryKey: String
        get() = if (isTestMode) KEY_TEST_LAST_RECOVERY_MS else KEY_LAST_RECOVERY_MS

    private val activeRecoveryRemainderKey: String
        get() = if (isTestMode) KEY_TEST_RECOVERY_REMAINDER_MS else KEY_RECOVERY_REMAINDER_MS

    val timerLimitSeconds: Int
        get() = if (isTestMode) {
            TEST_LIMIT_SECONDS
        } else {
            prefs.getInt(KEY_TIMER_LIMIT, DEFAULT_LIMIT_SECONDS).coerceAtMost(MAX_LIMIT_SECONDS)
        }

    fun updateTimerLimitSeconds(newLimitSeconds: Int) {
        val nowMs = trustedNowMs()
        if (isInCooldown(nowMs)) return
        if (isTestMode) {
            setTestMode(false, nowMs)
        }
        syncAutoRecovery(nowMs)
        val currentRemaining = remainingSeconds
        val clamped = minOf(currentRemaining, newLimitSeconds)
        prefs.edit {
            putInt(KEY_TIMER_LIMIT, newLimitSeconds)
            putInt(KEY_REMAINING_SECONDS, clamped)
            putLong(KEY_LAST_RECOVERY_MS, nowMs)
            putLong(KEY_RECOVERY_REMAINDER_MS, 0L)
        }
    }

    val remainingSeconds: Int
        get() {
            val key = activeRemainingKey
            if (!prefs.contains(key)) {
                return timerLimitSeconds
            }
            return prefs.getInt(key, timerLimitSeconds).coerceAtLeast(0)
        }

    val cooldownDurationSeconds: Int
        get() = if (isTestMode) TEST_COOLDOWN_SECONDS else effectiveCooldownMinutes * 60

    var hasActiveSubscription: Boolean
        get() = prefs.getBoolean(KEY_PREMIUM_SUBSCRIBED, false)
        set(value) {
            prefs.edit { putBoolean(KEY_PREMIUM_SUBSCRIBED, value) }
        }

    private val previewStartedAtMs: Long
        get() = prefs.getLong(KEY_PREMIUM_PREVIEW_STARTED_MS, 0L)

    fun canStartActiveRecoveryPreview(nowMs: Long = trustedNowMs()): Boolean {
        return !hasActiveSubscription && previewStartedAtMs == 0L
    }

    fun isActiveRecoveryPreviewActive(nowMs: Long = trustedNowMs()): Boolean {
        if (hasActiveSubscription) return false
        val started = previewStartedAtMs
        return started > 0L && (nowMs - started) in 0L until PREVIEW_DURATION_MS
    }

    fun activeRecoveryPreviewRemainingSeconds(nowMs: Long = trustedNowMs()): Int {
        if (!isActiveRecoveryPreviewActive(nowMs)) return 0
        val remainingMs = (previewStartedAtMs + PREVIEW_DURATION_MS - nowMs).coerceAtLeast(0L)
        return ((remainingMs + 999L) / 1000L).toInt()
    }

    fun startActiveRecoveryPreview(nowMs: Long = trustedNowMs()): Boolean {
        if (!canStartActiveRecoveryPreview(nowMs)) return false
        prefs.edit { putLong(KEY_PREMIUM_PREVIEW_STARTED_MS, nowMs) }
        return true
    }

    fun isPremiumActive(): Boolean = hasActiveSubscription

    fun isActiveRecoveryUnlocked(nowMs: Long = trustedNowMs()): Boolean {
        return hasActiveSubscription || isActiveRecoveryPreviewActive(nowMs)
    }

    val maxExcludedChannels: Int
        get() = if (isPremiumActive()) MAX_EXCLUDED_CHANNELS_PREMIUM else MAX_EXCLUDED_CHANNELS_FREE

    val autoRecoverySeconds: Int
        get() {
            val saved = prefs.getInt(KEY_AUTO_RECOVERY_SECONDS, DEFAULT_AUTO_RECOVERY_SECONDS)
            return if (saved in ALLOWED_AUTO_RECOVERY_SECONDS) saved else DEFAULT_AUTO_RECOVERY_SECONDS
        }

    val effectiveAutoRecoverySeconds: Int
        get() = if (isPremiumActive()) autoRecoverySeconds else DEFAULT_AUTO_RECOVERY_SECONDS

    fun updateAutoRecoverySeconds(seconds: Int, nowMs: Long = trustedNowMs()) {
        if (seconds !in ALLOWED_AUTO_RECOVERY_SECONDS || isInCooldown(nowMs)) return
        syncAutoRecovery(nowMs)
        prefs.edit {
            putInt(KEY_AUTO_RECOVERY_SECONDS, seconds)
            putLong(activeLastRecoveryKey, nowMs)
            putLong(activeRecoveryRemainderKey, 0L)
        }
    }

    val cooldownMinutes: Int
        get() {
            val saved = prefs.getInt(KEY_COOLDOWN_MINUTES, DEFAULT_COOLDOWN_MINUTES)
            return if (saved in ALLOWED_COOLDOWN_MINUTES) saved else DEFAULT_COOLDOWN_MINUTES
        }

    val effectiveCooldownMinutes: Int
        get() = if (isPremiumActive()) cooldownMinutes else DEFAULT_COOLDOWN_MINUTES

    fun updateCooldownMinutes(minutes: Int, nowMs: Long = trustedNowMs()) {
        if (minutes !in ALLOWED_COOLDOWN_MINUTES || isInCooldown(nowMs)) return
        prefs.edit { putInt(KEY_COOLDOWN_MINUTES, minutes) }
    }

    val activeRecoveryEnabled: Boolean
        get() = prefs.getBoolean(KEY_ACTIVE_RECOVERY_ENABLED, false)

    val isActiveRecoveryEnabled: Boolean
        get() = isActiveRecoveryUnlocked() && activeRecoveryEnabled

    fun setActiveRecoveryEnabled(enabled: Boolean, nowMs: Long = trustedNowMs()) {
        if (isInCooldown(nowMs)) return
        syncAutoRecovery(nowMs)
        prefs.edit {
            putBoolean(KEY_ACTIVE_RECOVERY_ENABLED, enabled)
            putLong(activeLastRecoveryKey, nowMs)
            putLong(activeRecoveryRemainderKey, 0L)
        }
    }

    val adRewardSeconds: Int
        get() = if (isTestMode) TEST_LIMIT_SECONDS else AD_REWARD_SECONDS

    private val recoverySeconds: Int
        get() = if (isTestMode) TEST_LIMIT_SECONDS else NORMAL_RECOVERY_SECONDS

    private var cooldownEndAtMs: Long
        get() = prefs.getLong(activeCooldownKey, 0L)
        set(value) {
            prefs.edit { putLong(activeCooldownKey, value) }
        }

    private var pauseEndAtMs: Long
        get() = prefs.getLong(KEY_PAUSE_END_MS, 0L)
        set(value) {
            prefs.edit { putLong(KEY_PAUSE_END_MS, value) }
        }

    fun trustedNowMs(): Long = TrustedClock.nowMs(appContext)

    fun isInCooldown(nowMs: Long = trustedNowMs()): Boolean {
        syncCooldown(nowMs)
        return cooldownEndAtMs > nowMs
    }

    fun cooldownRemainingMs(nowMs: Long = trustedNowMs()): Long {
        syncCooldown(nowMs)
        return (cooldownEndAtMs - nowMs).coerceAtLeast(0L)
    }

    fun isTimerPaused(nowMs: Long = trustedNowMs()): Boolean {
        syncPause(nowMs)
        return pauseEndAtMs > nowMs
    }

    fun activePauseMode(nowMs: Long = trustedNowMs()): PauseMode {
        if (!isTimerPaused(nowMs)) return PauseMode.ON
        return PauseMode.fromKey(prefs.getString(KEY_PAUSE_MODE, PauseMode.ON.key))
    }

    fun pauseRemainingSeconds(nowMs: Long = trustedNowMs()): Int {
        syncPause(nowMs)
        val diffMs = pauseEndAtMs - nowMs
        if (diffMs <= 0L) return 0
        return ((diffMs + 999L) / 1000L).toInt()
    }

    fun setPauseMode(mode: PauseMode, nowMs: Long = trustedNowMs()): Boolean {
        if (isInCooldown(nowMs)) return false
        syncAutoRecovery(nowMs)
        if (mode == PauseMode.ON) {
            prefs.edit {
                putLong(KEY_PAUSE_END_MS, 0L)
                putString(KEY_PAUSE_MODE, PauseMode.ON.key)
                putLong(KEY_LAST_RECOVERY_MS, nowMs)
                putLong(KEY_RECOVERY_REMAINDER_MS, 0L)
            }
        } else {
            val endAt = nowMs + mode.durationHours * 3_600_000L
            prefs.edit {
                putLong(KEY_PAUSE_END_MS, endAt)
                putString(KEY_PAUSE_MODE, mode.key)
                putLong(KEY_LAST_RECOVERY_MS, nowMs)
                putLong(KEY_RECOVERY_REMAINDER_MS, 0L)
            }
        }
        return true
    }

    fun syncPause(nowMs: Long = trustedNowMs()): Boolean {
        val endMs = pauseEndAtMs
        if (endMs !in 1L..nowMs) return false
        prefs.edit {
            putLong(KEY_PAUSE_END_MS, 0L)
            putString(KEY_PAUSE_MODE, PauseMode.ON.key)
            putLong(KEY_LAST_RECOVERY_MS, endMs)
            putLong(KEY_RECOVERY_REMAINDER_MS, 0L)
        }
        return true
    }

    // Checks if an active cooldown has finished and applies the post-cooldown recovery time.
    fun syncCooldown(nowMs: Long = trustedNowMs()): Boolean {
        val endMs = cooldownEndAtMs
        if (endMs !in 1L..nowMs) return false
        prefs.edit {
            putLong(activeCooldownKey, 0L)
            putInt(activeRemainingKey, recoverySeconds)
            putLong(activeLastRecoveryKey, endMs)
            putLong(activeRecoveryRemainderKey, 0L)
        }
        return true
    }

    // Auto Recovery: gains 1 second for every 2 seconds away when no consuming web app is active.
    fun syncAutoRecovery(nowMs: Long = trustedNowMs()): Boolean {
        syncCooldown(nowMs)
        syncPause(nowMs)

        if (cooldownEndAtMs > nowMs || pauseEndAtMs > nowMs || hasActiveConsumingWebApp()) {
            prefs.edit {
                putLong(activeLastRecoveryKey, nowMs)
                putLong(activeRecoveryRemainderKey, 0L)
            }
            return false
        }

        val currentRemaining = remainingSeconds
        val limit = timerLimitSeconds
        if (currentRemaining >= limit) {
            prefs.edit {
                putLong(activeLastRecoveryKey, nowMs)
                putLong(activeRecoveryRemainderKey, 0L)
            }
            return false
        }

        val lastRecoveryMs = prefs.getLong(activeLastRecoveryKey, 0L)
        if (lastRecoveryMs !in 1L..<nowMs) {
            prefs.edit { putLong(activeLastRecoveryKey, nowMs) }
            return false
        }

        val intervalMs = if (isActiveRecoveryEnabled) {
            ACTIVE_RECOVERY_PASSIVE_INTERVAL_MS
        } else {
            effectiveAutoRecoverySeconds * 1000L
        }
        val elapsedAwayMs = nowMs - lastRecoveryMs
        val remainderMs = prefs.getLong(activeRecoveryRemainderKey, 0L).coerceAtLeast(0L)
        val totalMs = elapsedAwayMs + remainderMs
        val gainedSeconds = (totalMs / intervalMs).toInt()
        if (gainedSeconds <= 0) return false

        val nextRemaining = minOf(limit, currentRemaining + gainedSeconds)
        val nextRemainder = if (nextRemaining >= limit) 0L else totalMs % intervalMs

        prefs.edit {
            putInt(activeRemainingKey, nextRemaining)
            putLong(activeLastRecoveryKey, nowMs)
            putLong(activeRecoveryRemainderKey, nextRemainder)
        }
        return true
    }

    // Active Recovery: watching a playing excluded YouTube video recovers timer at the selected speed.
    fun recoverActiveSeconds(elapsedMs: Long = 1000L, nowMs: Long = trustedNowMs()): Boolean {
        syncCooldown(nowMs)
        syncPause(nowMs)

        if (!isActiveRecoveryEnabled || cooldownEndAtMs > nowMs || pauseEndAtMs > nowMs) {
            prefs.edit {
                putLong(activeLastRecoveryKey, nowMs)
                putLong(activeRecoveryRemainderKey, 0L)
            }
            return false
        }

        val currentRemaining = remainingSeconds
        val limit = timerLimitSeconds
        if (currentRemaining >= limit) {
            prefs.edit {
                putLong(activeLastRecoveryKey, nowMs)
                putLong(activeRecoveryRemainderKey, 0L)
            }
            return false
        }

        val intervalMs = effectiveAutoRecoverySeconds * 1000L
        val remainderMs = prefs.getLong(activeRecoveryRemainderKey, 0L).coerceAtLeast(0L)
        val totalMs = remainderMs + elapsedMs.coerceAtLeast(0L)
        val gainedSeconds = (totalMs / intervalMs).toInt()
        val nextRemaining = minOf(limit, currentRemaining + gainedSeconds)
        val nextRemainder = if (nextRemaining >= limit) 0L else totalMs % intervalMs

        prefs.edit {
            if (nextRemaining != currentRemaining) {
                putInt(activeRemainingKey, nextRemaining)
            }
            putLong(activeLastRecoveryKey, nowMs)
            putLong(activeRecoveryRemainderKey, nextRemainder)
        }
        return gainedSeconds > 0
    }

    // Deducts active web app usage (1s normal, 2s Shorts/Reels) and triggers cooldown at zero.
    fun consumeSeconds(seconds: Int, nowMs: Long = trustedNowMs()): Boolean {
        syncCooldown(nowMs)
        syncPause(nowMs)
        if (cooldownEndAtMs > nowMs) return true
        if (pauseEndAtMs > nowMs) return false

        val toDeduct = synchronized(tickLock) {
            val delta = nowMs - lastConsumedTickMs
            if (delta in 0L until DEDUP_WINDOW_MS) {
                val extra = (seconds - lastConsumedRate).coerceAtLeast(0)
                if (extra == 0) return false
                lastConsumedRate = seconds
                extra
            } else {
                lastConsumedTickMs = nowMs
                lastConsumedRate = seconds
                seconds
            }
        }

        val next = (remainingSeconds - toDeduct).coerceAtLeast(0)
        if (next == 0) {
            val endAt = nowMs + cooldownDurationSeconds * 1000L
            prefs.edit {
                putInt(activeRemainingKey, 0)
                putLong(activeCooldownKey, endAt)
                putLong(activeLastRecoveryKey, nowMs)
                putLong(activeRecoveryRemainderKey, 0L)
            }
            return true
        }

        prefs.edit {
            putInt(activeRemainingKey, next)
            putLong(activeLastRecoveryKey, nowMs)
            putLong(activeRecoveryRemainderKey, 0L)
        }
        return false
    }

    fun canWatchRewardedAd(nowMs: Long = trustedNowMs()): Boolean {
        return recentAdTimestamps(nowMs).size < MAX_ADS_PER_WINDOW
    }

    fun grantAdRewardSeconds(extraSeconds: Int = adRewardSeconds, nowMs: Long = trustedNowMs()) {
        val next = remainingSeconds + extraSeconds
        val updatedTimestamps = recentAdTimestamps(nowMs) + nowMs
        prefs.edit {
            putLong(activeCooldownKey, 0L)
            putInt(activeRemainingKey, next)
            putLong(activeLastRecoveryKey, nowMs)
            putLong(activeRecoveryRemainderKey, 0L)
            putString(KEY_AD_REWARD_TIMESTAMPS, updatedTimestamps.joinToString(","))
        }
    }

    private fun recentAdTimestamps(nowMs: Long): List<Long> {
        val raw = prefs.getString(KEY_AD_REWARD_TIMESTAMPS, null).orEmpty()
        if (raw.isEmpty()) return emptyList()
        val cutoff = nowMs - AD_LIMIT_WINDOW_MS
        return raw.split(',')
            .mapNotNull { it.toLongOrNull() }
            .filter { it in (cutoff + 1)..nowMs }
    }

    internal fun shiftTimestamps(shiftMs: Long) {
        prefs.edit {
            val cooldownEnd = prefs.getLong(KEY_COOLDOWN_END_MS, 0L)
            if (cooldownEnd > 0L) {
                putLong(KEY_COOLDOWN_END_MS, cooldownEnd + shiftMs)
            }
            val pauseEnd = prefs.getLong(KEY_PAUSE_END_MS, 0L)
            if (pauseEnd > 0L) {
                putLong(KEY_PAUSE_END_MS, pauseEnd + shiftMs)
            }
            val lastRecovery = prefs.getLong(KEY_LAST_RECOVERY_MS, 0L)
            if (lastRecovery > 0L) {
                putLong(KEY_LAST_RECOVERY_MS, lastRecovery + shiftMs)
            }
            val testCooldownEnd = prefs.getLong(KEY_TEST_COOLDOWN_END_MS, 0L)
            if (testCooldownEnd > 0L) {
                putLong(KEY_TEST_COOLDOWN_END_MS, testCooldownEnd + shiftMs)
            }
            val testLastRecovery = prefs.getLong(KEY_TEST_LAST_RECOVERY_MS, 0L)
            if (testLastRecovery > 0L) {
                putLong(KEY_TEST_LAST_RECOVERY_MS, testLastRecovery + shiftMs)
            }
            val previewStart = prefs.getLong(KEY_PREMIUM_PREVIEW_STARTED_MS, 0L)
            if (previewStart > 0L) {
                putLong(KEY_PREMIUM_PREVIEW_STARTED_MS, previewStart + shiftMs)
            }
            val rawAds = prefs.getString(KEY_AD_REWARD_TIMESTAMPS, null).orEmpty()
            if (rawAds.isNotEmpty()) {
                val shifted = rawAds.split(',')
                    .mapNotNull { it.toLongOrNull() }
                    .map { it + shiftMs }
                    .filter { it > 0L }
                putString(KEY_AD_REWARD_TIMESTAMPS, shifted.joinToString(","))
            }
        }
    }

    companion object {
        private const val PREFS_NAME = "desocial_prefs"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_ENABLED_PLATFORMS = "enabled_platforms"
        private const val KEY_CUSTOM_PLATFORMS = "custom_platforms"
        private const val KEY_EXCLUDED_CHANNELS = "excluded_youtube_channels"
        private const val KEY_DEVELOPER_MODE = "developer_mode"
        private const val KEY_CLEAR_SYNC = "clear_sync"
        private const val KEY_HIDE_OPEN_IN_APP_PROMPTS = "hide_open_in_app_prompts"
        private const val KEY_VISITED_OTHER_HOSTS = "visited_other_hosts"
        private const val KEY_TIMER_LIMIT = "timer_limit_seconds"
        private const val KEY_REMAINING_SECONDS = "remaining_seconds"
        private const val KEY_COOLDOWN_END_MS = "cooldown_end_ms"
        private const val KEY_TEST_TIMER_ENABLED = "test_timer_enabled"
        private const val KEY_TEST_REMAINING_SECONDS = "test_remaining_seconds"
        private const val KEY_TEST_COOLDOWN_END_MS = "test_cooldown_end_ms"
        private const val KEY_TEST_LAST_RECOVERY_MS = "test_last_recovery_ms"
        private const val KEY_TEST_RECOVERY_REMAINDER_MS = "test_recovery_remainder_ms"
        private const val KEY_PAUSE_END_MS = "pause_end_ms"
        private const val KEY_PAUSE_MODE = "pause_mode"
        private const val KEY_LAST_RECOVERY_MS = "last_recovery_ms"
        private const val KEY_RECOVERY_REMAINDER_MS = "recovery_remainder_ms"
        private const val KEY_AD_REWARD_TIMESTAMPS = "ad_reward_timestamps"
        private const val KEY_SHIELD_ENABLED_PREFIX = "shield_enabled_"
        private const val KEY_SHIELD_ADVANCE_PREFIX = "shield_advance_"
        private const val KEY_VIDEO_SPEED_ENABLED = "video_speed_enabled"
        private const val KEY_VIDEO_SPEED = "video_speed"
        private const val KEY_GUIDE_FIRST_SHOWN_MS = "guide_first_shown_ms"
        private const val KEY_GUIDE_DONE_MANAGE = "guide_done_manage"
        private const val KEY_GUIDE_DONE_SHIELD = "guide_done_shield"
        private const val KEY_GUIDE_DONE_HOME = "guide_done_home"
        private const val KEY_SHORTCUT_ATTEMPTS_PREFIX = "shortcut_pin_attempts_"
        private const val KEY_GUIDE_AUTO_SWIPED = "guide_auto_swiped"
        private const val KEY_PREMIUM_SUBSCRIBED = "premium_subscribed"
        private const val KEY_PREMIUM_PREVIEW_STARTED_MS = "premium_preview_started_ms"
        private const val KEY_AUTO_RECOVERY_SECONDS = "auto_recovery_seconds"
        private const val KEY_COOLDOWN_MINUTES = "cooldown_minutes"
        private const val KEY_ACTIVE_RECOVERY_ENABLED = "active_recovery_enabled"

        private const val DAY_MS = 24L * 60 * 60 * 1000
        private const val GUIDE_DURATION_MS = DAY_MS
        private const val PREVIEW_DURATION_MS = 7L * DAY_MS

        const val MAX_EXCLUDED_CHANNELS_FREE = 1
        const val MAX_EXCLUDED_CHANNELS_PREMIUM = 10
        const val DEFAULT_AUTO_RECOVERY_SECONDS = 2
        const val DEFAULT_COOLDOWN_MINUTES = 5
        const val ACTIVE_RECOVERY_PASSIVE_SECONDS = 8
        private const val ACTIVE_RECOVERY_PASSIVE_INTERVAL_MS = ACTIVE_RECOVERY_PASSIVE_SECONDS * 1000L
        val ALLOWED_AUTO_RECOVERY_SECONDS = listOf(2, 3, 4)
        val ALLOWED_COOLDOWN_MINUTES = listOf(5, 15, 30)
        const val MIN_VIDEO_SPEED = 0.25f
        const val MAX_VIDEO_SPEED = 3.0f
        const val VIDEO_SPEED_STEP = 0.25f
        const val DEFAULT_VIDEO_SPEED = 2.0f

        fun formatVideoSpeed(speed: Float): String {
            val quarterSteps = (speed * 4f).roundToInt()
            return when (quarterSteps % 4) {
                0 -> "${quarterSteps / 4}x"
                2 -> "${quarterSteps / 4}.5x"
                else -> "${quarterSteps / 4}.${(quarterSteps % 4) * 25}x"
            }
        }

        const val TEST_LIMIT_SECONDS = 10
        const val DEFAULT_LIMIT_SECONDS = 60 * 60
        const val MAX_LIMIT_SECONDS = 120 * 60
        const val AD_REWARD_SECONDS = 30 * 60
        const val MAX_ADS_PER_WINDOW = 2
        private const val AD_LIMIT_WINDOW_MS = 10 * 60_000L
        private const val TEST_COOLDOWN_SECONDS = 10
        private const val NORMAL_RECOVERY_SECONDS = 30 * 60
        private const val DEDUP_WINDOW_MS = 850L

        private val activeWebApps = mutableMapOf<Int, Boolean>()
        private val tickLock = Any()
        private var lastConsumedTickMs: Long = 0L
        private var lastConsumedRate: Int = 0

        @Synchronized
        fun setWebAppSession(token: Int, consuming: Boolean) {
            activeWebApps[token] = consuming
        }

        @Synchronized
        fun clearWebAppSession(token: Int) {
            activeWebApps.remove(token)
        }

        @Synchronized
        fun hasActiveConsumingWebApp(): Boolean = activeWebApps.values.any { it }

        fun isTimerStateKey(key: String?): Boolean {
            return key == KEY_REMAINING_SECONDS ||
                key == KEY_COOLDOWN_END_MS ||
                key == KEY_TEST_TIMER_ENABLED ||
                key == KEY_TEST_REMAINING_SECONDS ||
                key == KEY_TEST_COOLDOWN_END_MS ||
                key == KEY_PAUSE_END_MS ||
                key == KEY_TIMER_LIMIT ||
                key == KEY_EXCLUDED_CHANNELS ||
                key == KEY_PREMIUM_SUBSCRIBED ||
                key == KEY_PREMIUM_PREVIEW_STARTED_MS ||
                key == KEY_AUTO_RECOVERY_SECONDS ||
                key == KEY_COOLDOWN_MINUTES ||
                key == KEY_ACTIVE_RECOVERY_ENABLED
        }
    }
}
