package com.opensource.desocial.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.core.content.edit
import com.opensource.desocial.BuildConfig
import com.opensource.desocial.R
import com.opensource.desocial.model.ShieldFilter
import com.opensource.desocial.model.ShieldFilters
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

enum class FilterSyncStatus {
    IDLE,
    SYNCING,
    UPDATED,
    ALREADY_UPDATED,
    FAILED,
}

data class FilterSyncState(
    val status: FilterSyncStatus,
    val lastSyncedAtMs: Long,
    val isManual: Boolean = false,
)

object FilterSync {

    private const val PREFS_NAME = "desocial_filter_sync"
    private const val KEY_LAST_SYNCED_MS = "last_synced_ms"
    private const val KEY_AUTO_SYNC_PAUSED_UNTIL_MS = "auto_sync_paused_until_ms"
    private const val KEY_CACHED_VERSION_CODE = "cached_version_code"
    private const val KEY_ETAG_PREFIX = "etag_"
    private const val CACHE_DIR_NAME = "filters_cache"
    private const val RAW_BASE_URL =
        "https://raw.githubusercontent.com/RohanGuchhait/DeSocial/main/app/src/main/assets/"
    private const val AUTO_SYNC_COOLDOWN_MS = 6 * 60 * 60 * 1000L
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 15_000
    private const val INITIAL_PROBE_FAIL_LIMIT = 1

    private val CSS_COMMENT_REGEX = Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL)
    private val executor = Executors.newSingleThreadExecutor()
    private val fetchPool = Executors.newFixedThreadPool(4)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<(FilterSyncState) -> Unit>()

    @Volatile
    private var cacheVersionChecked = false

    @Volatile
    private var currentStatus = FilterSyncStatus.IDLE

    @Volatile
    private var isSyncRunning = false

    @Volatile
    private var lastSyncWasManual = false

    fun getState(context: Context): FilterSyncState {
        ensureCacheMatchesAppVersion(context)
        val lastSynced = syncPrefs(context).getLong(KEY_LAST_SYNCED_MS, 0L)
        return FilterSyncState(currentStatus, lastSynced, lastSyncWasManual)
    }

    fun addListener(context: Context, listener: (FilterSyncState) -> Unit) {
        listeners.add(listener)
        listener(getState(context))
    }

    fun removeListener(listener: (FilterSyncState) -> Unit) {
        listeners.remove(listener)
    }

    fun isSyncDisabled(context: Context): Boolean {
        val appPrefs = AppPrefs(context)
        return appPrefs.developerMode && appPrefs.clearSync
    }

    fun syncOnAppOpen(context: Context) {
        if (isSyncRunning || isSyncDisabled(context)) return
        val prefs = syncPrefs(context)
        val now = System.currentTimeMillis()
        if (now < prefs.getLong(KEY_AUTO_SYNC_PAUSED_UNTIL_MS, 0L)) return
        val lastSynced = prefs.getLong(KEY_LAST_SYNCED_MS, 0L)
        if (now - lastSynced < AUTO_SYNC_COOLDOWN_MS) return
        startSync(context.applicationContext, manual = false)
    }

    fun syncNow(context: Context) {
        if (isSyncRunning || isSyncDisabled(context)) return
        syncPrefs(context).edit { remove(KEY_AUTO_SYNC_PAUSED_UNTIL_MS) }
        startSync(context.applicationContext, manual = true)
    }

    fun clearSync(context: Context) {
        val appContext = context.applicationContext
        File(appContext.filesDir, CACHE_DIR_NAME).deleteRecursively()
        syncPrefs(appContext).edit {
            clear()
            putInt(KEY_CACHED_VERSION_CODE, BuildConfig.VERSION_CODE)
        }
        cacheVersionChecked = true
        lastSyncWasManual = false
        currentStatus = FilterSyncStatus.IDLE
        notifyListeners(appContext)
    }

    fun readCss(context: Context, assetPath: String): String {
        if (isSyncDisabled(context)) {
            return readBundledAsset(context, assetPath)
        }
        ensureCacheMatchesAppVersion(context)
        val cached = cacheFile(context, assetPath)
        if (cached.isFile) {
            return try {
                cached.readText()
            } catch (_: Exception) {
                readBundledAsset(context, assetPath)
            }
        }
        return readBundledAsset(context, assetPath)
    }

    fun hasCssRules(css: String): Boolean {
        if (css.isBlank()) return false
        return CSS_COMMENT_REGEX.replace(css, "").isNotBlank()
    }

    fun isFilterAvailable(context: Context, filter: ShieldFilter): Boolean {
        if (filter.jsAsset != null || filter.hasSpeedSelector) return true
        val baseAvailable = filter.cssAsset?.let { hasCssRules(readCss(context, it)) } ?: false
        if (baseAvailable) return true
        val advanceAvailable = filter.advanceCssAsset?.let { hasCssRules(readCss(context, it)) } ?: false
        return advanceAvailable
    }

    fun formatRelativeTime(context: Context, timestampMs: Long): String {
        val elapsedSec = ((System.currentTimeMillis() - timestampMs) / 1000L).coerceAtLeast(0L)
        return when {
            elapsedSec < 60L -> context.getString(R.string.sync_time_just_now)
            elapsedSec < 3600L -> context.getString(R.string.sync_time_minutes_ago, (elapsedSec / 60L).toInt())
            elapsedSec < 86_400L -> context.getString(R.string.sync_time_hours_ago, (elapsedSec / 3600L).toInt())
            else -> context.getString(R.string.sync_time_days_ago, (elapsedSec / 86_400L).toInt())
        }
    }

    private fun startSync(appContext: Context, manual: Boolean) {
        if (!hasNetworkConnection(appContext)) {
            lastSyncWasManual = manual
            currentStatus = if (manual) FilterSyncStatus.FAILED else FilterSyncStatus.IDLE
            notifyListeners(appContext)
            return
        }

        isSyncRunning = true
        lastSyncWasManual = manual
        if (manual) {
            currentStatus = FilterSyncStatus.SYNCING
            notifyListeners(appContext)
        }

        executor.execute {
            ensureCacheMatchesAppVersion(appContext)
            val assets = ShieldFilters.allCssAssets()
            val prefs = syncPrefs(appContext)
            var anyChanged = false
            var succeeded = 0
            var initialFailures = 0
            var startIndex = 0

            // Probe sequentially first so offline or hanging networks fail fast instead of stalling.
            while (startIndex < assets.size && succeeded == 0 && initialFailures < INITIAL_PROBE_FAIL_LIMIT) {
                val outcome = fetchSingleCss(appContext, prefs, assets[startIndex])
                startIndex++
                if (outcome == FetchOutcome.ERROR) {
                    initialFailures++
                } else {
                    succeeded++
                    if (outcome == FetchOutcome.CHANGED) {
                        if (!anyChanged && !manual) {
                            currentStatus = FilterSyncStatus.SYNCING
                            notifyListeners(appContext)
                        }
                        anyChanged = true
                    }
                }
            }

            if (succeeded > 0 && startIndex < assets.size) {
                val remaining = assets.subList(startIndex, assets.size)
                val tasks = remaining.map { assetPath ->
                    Callable { fetchSingleCss(appContext, prefs, assetPath) }
                }
                val futures = fetchPool.invokeAll(tasks)
                for (future in futures) {
                    val outcome = try {
                        future.get()
                    } catch (_: Exception) {
                        FetchOutcome.ERROR
                    }
                    if (outcome != FetchOutcome.ERROR) {
                        succeeded++
                    }
                    if (outcome == FetchOutcome.CHANGED) {
                        if (!anyChanged && !manual) {
                            currentStatus = FilterSyncStatus.SYNCING
                            notifyListeners(appContext)
                        }
                        anyChanged = true
                    }
                }
            }

            isSyncRunning = false
            if (succeeded == 0) {
                currentStatus = if (manual) FilterSyncStatus.FAILED else FilterSyncStatus.IDLE
            } else {
                prefs.edit { putLong(KEY_LAST_SYNCED_MS, System.currentTimeMillis()) }
                currentStatus = if (anyChanged) {
                    FilterSyncStatus.UPDATED
                } else {
                    FilterSyncStatus.ALREADY_UPDATED
                }
            }
            notifyListeners(appContext)
        }
    }

    private enum class FetchOutcome { CHANGED, UNCHANGED, ERROR }

    private fun fetchSingleCss(
        context: Context,
        prefs: android.content.SharedPreferences,
        assetPath: String,
    ): FetchOutcome {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(RAW_BASE_URL + assetPath).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                useCaches = false
                val savedEtag = prefs.getString(KEY_ETAG_PREFIX + assetPath, null)
                if (!savedEtag.isNullOrBlank()) {
                    setRequestProperty("If-None-Match", savedEtag)
                }
            }

            when (conn.responseCode) {
                HttpURLConnection.HTTP_NOT_MODIFIED -> FetchOutcome.UNCHANGED
                HttpURLConnection.HTTP_OK -> {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val previous = readCss(context, assetPath)
                    writeCache(context, assetPath, body)
                    conn.getHeaderField("ETag")?.let { etag ->
                        prefs.edit { putString(KEY_ETAG_PREFIX + assetPath, etag) }
                    }
                    if (body != previous) FetchOutcome.CHANGED else FetchOutcome.UNCHANGED
                }
                HttpURLConnection.HTTP_NOT_FOUND -> {
                    val previous = readCss(context, assetPath)
                    writeCache(context, assetPath, "")
                    prefs.edit { remove(KEY_ETAG_PREFIX + assetPath) }
                    if (hasCssRules(previous)) FetchOutcome.CHANGED else FetchOutcome.UNCHANGED
                }
                else -> FetchOutcome.ERROR
            }
        } catch (_: Exception) {
            FetchOutcome.ERROR
        } finally {
            conn?.disconnect()
        }
    }

    private fun hasNetworkConnection(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun ensureCacheMatchesAppVersion(context: Context) {
        if (cacheVersionChecked) return
        synchronized(this) {
            if (cacheVersionChecked) return
            val prefs = syncPrefs(context)
            val cachedVersion = prefs.getInt(KEY_CACHED_VERSION_CODE, -1)
            if (cachedVersion != BuildConfig.VERSION_CODE) {
                File(context.applicationContext.filesDir, CACHE_DIR_NAME).deleteRecursively()
                prefs.edit {
                    clear()
                    putInt(KEY_CACHED_VERSION_CODE, BuildConfig.VERSION_CODE)
                }
            }
            cacheVersionChecked = true
        }
    }

    private fun writeCache(context: Context, assetPath: String, content: String) {
        val file = cacheFile(context, assetPath)
        file.parentFile?.mkdirs()
        file.writeText(content)
    }

    private fun cacheFile(context: Context, assetPath: String): File =
        File(File(context.filesDir, CACHE_DIR_NAME), assetPath)

    private fun readBundledAsset(context: Context, assetPath: String): String {
        return try {
            context.assets.open(assetPath).bufferedReader().use { it.readText() }
        } catch (_: Exception) {
            ""
        }
    }

    private fun syncPrefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun notifyListeners(context: Context) {
        val state = getState(context)
        mainHandler.post {
            for (listener in listeners) {
                listener(state)
            }
        }
    }
}
