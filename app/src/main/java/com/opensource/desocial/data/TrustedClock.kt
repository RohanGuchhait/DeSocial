package com.opensource.desocial.data

import android.content.Context
import android.os.SystemClock
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Provides monotonic timestamps anchored to online UTC time and CPU uptime
 * (elapsedRealtime) so changing the device system clock cannot tamper with timers.
 */
object TrustedClock {

    private const val PREFS_NAME = "desocial_clock"
    private const val KEY_ANCHOR_BASE_MS = "anchor_base_ms"
    private const val KEY_ANCHOR_ELAPSED_MS = "anchor_elapsed_ms"
    private const val KEY_ANCHOR_VERIFIED = "anchor_verified"
    private const val KEY_LAST_TRUSTED_MS = "last_trusted_ms"

    private const val MIN_SYNC_INTERVAL_MS = 60_000L
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 15_000

    private val TIME_ENDPOINTS = listOf(
        "https://clients3.google.com/generate_204",
        "https://1.1.1.1"
    )

    private val executor = Executors.newSingleThreadExecutor()
    private val syncing = AtomicBoolean(false)

    @Volatile
    private var lastSyncAttemptElapsedMs: Long = -MIN_SYNC_INTERVAL_MS

    @Volatile
    private var rebootBaseElapsedMs: Long = -1L

    @Volatile
    private var needsPostRebootSync: Boolean = false

    @Synchronized
    fun nowMs(context: Context): Long {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val elapsed = SystemClock.elapsedRealtime()
        var baseMs = prefs.getLong(KEY_ANCHOR_BASE_MS, 0L)
        var anchorElapsed = prefs.getLong(KEY_ANCHOR_ELAPSED_MS, -1L)
        val lastTrusted = prefs.getLong(KEY_LAST_TRUSTED_MS, 0L)

        // First-ever launch: seed from wall clock once, then advance strictly via CPU uptime.
        if (baseMs <= 0L || anchorElapsed < 0L) {
            baseMs = System.currentTimeMillis()
            anchorElapsed = elapsed
            prefs.edit()
                .putLong(KEY_ANCHOR_BASE_MS, baseMs)
                .putLong(KEY_ANCHOR_ELAPSED_MS, anchorElapsed)
                .putBoolean(KEY_ANCHOR_VERIFIED, false)
                .putLong(KEY_LAST_TRUSTED_MS, baseMs)
                .apply()
            syncAsync(context)
            return baseMs
        }

        val candidate: Long
        if (elapsed >= anchorElapsed) {
            rebootBaseElapsedMs = -1L
            candidate = baseMs + (elapsed - anchorElapsed)
        } else {
            // Device rebooted so elapsedRealtime reset; keep advancing monotonically until online sync.
            if (rebootBaseElapsedMs < 0L) {
                rebootBaseElapsedMs = elapsed
                needsPostRebootSync = true
            }
            val sinceRebootObserved = (elapsed - rebootBaseElapsedMs).coerceAtLeast(0L)
            candidate = lastTrusted + sinceRebootObserved
            syncAsync(context, force = true)
        }

        val monotonic = maxOf(candidate, lastTrusted)
        if (monotonic > lastTrusted) {
            prefs.edit().putLong(KEY_LAST_TRUSTED_MS, monotonic).apply()
        }
        return monotonic
    }

    fun syncAsync(context: Context, force: Boolean = false) {
        val elapsed = SystemClock.elapsedRealtime()
        if (!force && !needsPostRebootSync && elapsed - lastSyncAttemptElapsedMs < MIN_SYNC_INTERVAL_MS) {
            return
        }
        if (!syncing.compareAndSet(false, true)) return

        val appContext = context.applicationContext
        lastSyncAttemptElapsedMs = elapsed

        executor.execute {
            try {
                val onlineMs = fetchOnlineTimeMs() ?: return@execute
                applyOnlineAnchor(appContext, onlineMs)
            } finally {
                syncing.set(false)
            }
        }
    }

    @Synchronized
    private fun applyOnlineAnchor(context: Context, onlineMs: Long) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val wasVerified = prefs.getBoolean(KEY_ANCHOR_VERIFIED, false)
        val previousNow = nowMs(context)
        val currentElapsed = SystemClock.elapsedRealtime()
        val lastTrusted = prefs.getLong(KEY_LAST_TRUSTED_MS, 0L)

        // When upgrading from an unverified initial fallback clock, shift active deadlines
        // so an incorrect initial device clock does not cut short or extend an active timer.
        if (!wasVerified && previousNow > 0L) {
            val shiftMs = onlineMs - previousNow
            if (shiftMs != 0L) {
                AppPrefs(context).shiftTimestamps(shiftMs)
            }
        }

        val trustedMs = if (wasVerified) maxOf(onlineMs, lastTrusted) else onlineMs
        rebootBaseElapsedMs = -1L
        needsPostRebootSync = false

        prefs.edit()
            .putLong(KEY_ANCHOR_BASE_MS, trustedMs)
            .putLong(KEY_ANCHOR_ELAPSED_MS, currentElapsed)
            .putBoolean(KEY_ANCHOR_VERIFIED, true)
            .putLong(KEY_LAST_TRUSTED_MS, trustedMs)
            .apply()
    }

    private fun fetchOnlineTimeMs(): Long? {
        for (endpoint in TIME_ENDPOINTS) {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "HEAD"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    useCaches = false
                    instanceFollowRedirects = false
                }
                connection.connect()
                val dateMs = connection.date
                if (dateMs > 1_700_000_000_000L) {
                    return dateMs
                }
            } catch (_: Exception) {
                // Try next endpoint if unreachable.
            } finally {
                connection?.disconnect()
            }
        }
        return null
    }
}
