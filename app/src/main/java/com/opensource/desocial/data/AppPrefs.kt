package com.opensource.desocial.data

import android.content.Context
import androidx.core.content.edit
import com.opensource.desocial.model.RecommendedFilters
import com.opensource.desocial.model.ShieldFilters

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

    fun getFilterSpeed(filterId: String): Float {
        return prefs.getFloat(
            "$KEY_SHIELD_SPEED_PREFIX$filterId",
            ShieldFilters.DEFAULT_VIDEO_SPEED,
        )
    }

    fun setFilterSpeed(filterId: String, speed: Float) {
        prefs.edit { putFloat("$KEY_SHIELD_SPEED_PREFIX$filterId", speed) }
    }

    var excludeYouTube: Boolean
        get() = prefs.getBoolean(KEY_EXCLUDE_YOUTUBE, false)
        set(value) {
            if (isInCooldown()) return
            prefs.edit { putBoolean(KEY_EXCLUDE_YOUTUBE, value) }
        }

    var developerMode: Boolean
        get() = prefs.getBoolean(KEY_DEVELOPER_MODE, false)
        set(value) {
            prefs.edit { putBoolean(KEY_DEVELOPER_MODE, value) }
        }

    var simpleView: Boolean
        get() = prefs.getBoolean(KEY_SIMPLE_VIEW, false)
        set(value) {
            prefs.edit { putBoolean(KEY_SIMPLE_VIEW, value) }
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

    val timerLimitSeconds: Int
        get() = prefs.getInt(KEY_TIMER_LIMIT, DEFAULT_LIMIT_SECONDS)

    fun updateTimerLimitSeconds(newLimitSeconds: Int) {
        val nowMs = trustedNowMs()
        if (isInCooldown(nowMs)) return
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
            if (!prefs.contains(KEY_REMAINING_SECONDS)) {
                return timerLimitSeconds
            }
            return prefs.getInt(KEY_REMAINING_SECONDS, timerLimitSeconds).coerceAtLeast(0)
        }

    val isTestMode: Boolean
        get() = timerLimitSeconds == TEST_LIMIT_SECONDS

    val cooldownDurationSeconds: Int
        get() = if (isTestMode) TEST_COOLDOWN_SECONDS else NORMAL_COOLDOWN_SECONDS

    private val recoverySeconds: Int
        get() = if (isTestMode) TEST_LIMIT_SECONDS else NORMAL_RECOVERY_SECONDS

    private var cooldownEndAtMs: Long
        get() = prefs.getLong(KEY_COOLDOWN_END_MS, 0L)
        set(value) {
            prefs.edit { putLong(KEY_COOLDOWN_END_MS, value) }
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
            putLong(KEY_COOLDOWN_END_MS, 0L)
            putInt(KEY_REMAINING_SECONDS, recoverySeconds)
            putLong(KEY_LAST_RECOVERY_MS, endMs)
            putLong(KEY_RECOVERY_REMAINDER_MS, 0L)
        }
        return true
    }

    // Auto Recovery: gains 1 second for every 3 seconds away when no consuming web app is active.
    fun syncAutoRecovery(nowMs: Long = trustedNowMs()): Boolean {
        syncCooldown(nowMs)
        syncPause(nowMs)

        if (cooldownEndAtMs > nowMs || pauseEndAtMs > nowMs || hasActiveConsumingWebApp()) {
            prefs.edit {
                putLong(KEY_LAST_RECOVERY_MS, nowMs)
                putLong(KEY_RECOVERY_REMAINDER_MS, 0L)
            }
            return false
        }

        val currentRemaining = remainingSeconds
        val limit = timerLimitSeconds
        if (currentRemaining >= limit) {
            prefs.edit {
                putLong(KEY_LAST_RECOVERY_MS, nowMs)
                putLong(KEY_RECOVERY_REMAINDER_MS, 0L)
            }
            return false
        }

        val lastRecoveryMs = prefs.getLong(KEY_LAST_RECOVERY_MS, 0L)
        if (lastRecoveryMs !in 1L..<nowMs) {
            prefs.edit { putLong(KEY_LAST_RECOVERY_MS, nowMs) }
            return false
        }

        val elapsedAwayMs = nowMs - lastRecoveryMs
        val remainderMs = prefs.getLong(KEY_RECOVERY_REMAINDER_MS, 0L).coerceAtLeast(0L)
        val totalMs = elapsedAwayMs + remainderMs
        val gainedSeconds = (totalMs / AUTO_RECOVERY_INTERVAL_MS).toInt()
        if (gainedSeconds <= 0) return false

        val nextRemaining = minOf(limit, currentRemaining + gainedSeconds)
        val nextRemainder = if (nextRemaining >= limit) 0L else totalMs % AUTO_RECOVERY_INTERVAL_MS

        prefs.edit {
            putInt(KEY_REMAINING_SECONDS, nextRemaining)
            putLong(KEY_LAST_RECOVERY_MS, nowMs)
            putLong(KEY_RECOVERY_REMAINDER_MS, nextRemainder)
        }
        return true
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
                putInt(KEY_REMAINING_SECONDS, 0)
                putLong(KEY_COOLDOWN_END_MS, endAt)
                putLong(KEY_LAST_RECOVERY_MS, nowMs)
                putLong(KEY_RECOVERY_REMAINDER_MS, 0L)
            }
            return true
        }

        prefs.edit {
            putInt(KEY_REMAINING_SECONDS, next)
            putLong(KEY_LAST_RECOVERY_MS, nowMs)
            putLong(KEY_RECOVERY_REMAINDER_MS, 0L)
        }
        return false
    }

    fun canWatchRewardedAd(nowMs: Long = trustedNowMs()): Boolean {
        return recentAdTimestamps(nowMs).size < MAX_ADS_PER_WINDOW
    }

    fun grantAdRewardSeconds(extraSeconds: Int = AD_REWARD_SECONDS, nowMs: Long = trustedNowMs()) {
        val next = remainingSeconds + extraSeconds
        val updatedTimestamps = recentAdTimestamps(nowMs) + nowMs
        prefs.edit {
            putLong(KEY_COOLDOWN_END_MS, 0L)
            putInt(KEY_REMAINING_SECONDS, next)
            putLong(KEY_LAST_RECOVERY_MS, nowMs)
            putLong(KEY_RECOVERY_REMAINDER_MS, 0L)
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
        private const val KEY_EXCLUDE_YOUTUBE = "exclude_youtube"
        private const val KEY_DEVELOPER_MODE = "developer_mode"
        private const val KEY_SIMPLE_VIEW = "simple_view"
        private const val KEY_CLEAR_SYNC = "clear_sync"
        private const val KEY_HIDE_OPEN_IN_APP_PROMPTS = "hide_open_in_app_prompts"
        private const val KEY_VISITED_OTHER_HOSTS = "visited_other_hosts"
        private const val KEY_TIMER_LIMIT = "timer_limit_seconds"
        private const val KEY_REMAINING_SECONDS = "remaining_seconds"
        private const val KEY_COOLDOWN_END_MS = "cooldown_end_ms"
        private const val KEY_PAUSE_END_MS = "pause_end_ms"
        private const val KEY_PAUSE_MODE = "pause_mode"
        private const val KEY_LAST_RECOVERY_MS = "last_recovery_ms"
        private const val KEY_RECOVERY_REMAINDER_MS = "recovery_remainder_ms"
        private const val KEY_AD_REWARD_TIMESTAMPS = "ad_reward_timestamps"
        private const val KEY_SHIELD_ENABLED_PREFIX = "shield_enabled_"
        private const val KEY_SHIELD_ADVANCE_PREFIX = "shield_advance_"
        private const val KEY_SHIELD_SPEED_PREFIX = "shield_speed_"
        private const val KEY_GUIDE_FIRST_SHOWN_MS = "guide_first_shown_ms"
        private const val KEY_GUIDE_DONE_MANAGE = "guide_done_manage"
        private const val KEY_GUIDE_DONE_SHIELD = "guide_done_shield"
        private const val KEY_GUIDE_DONE_HOME = "guide_done_home"
        private const val KEY_GUIDE_AUTO_SWIPED = "guide_auto_swiped"

        private const val GUIDE_DURATION_MS = 24L * 60 * 60 * 1000

        const val TEST_LIMIT_SECONDS = 10
        const val DEFAULT_LIMIT_SECONDS = 60 * 60
        const val AD_REWARD_SECONDS = 30 * 60
        const val MAX_ADS_PER_WINDOW = 2
        private const val AD_LIMIT_WINDOW_MS = 10 * 60_000L
        private const val TEST_COOLDOWN_SECONDS = 5
        private const val NORMAL_COOLDOWN_SECONDS = 5 * 60
        private const val NORMAL_RECOVERY_SECONDS = 30 * 60
        private const val AUTO_RECOVERY_INTERVAL_MS = 3_000L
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
                key == KEY_PAUSE_END_MS ||
                key == KEY_TIMER_LIMIT ||
                key == KEY_EXCLUDE_YOUTUBE
        }
    }
}
