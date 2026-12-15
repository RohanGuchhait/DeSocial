package com.opensource.desocial.ui.main

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.opensource.desocial.R
import com.opensource.desocial.data.AppPrefs
import com.opensource.desocial.data.FilterSync
import com.opensource.desocial.data.FilterSyncState
import com.opensource.desocial.data.FilterSyncStatus
import com.opensource.desocial.data.TrustedClock
import com.opensource.desocial.databinding.ActivityMainBinding
import com.opensource.desocial.model.Platform
import com.opensource.desocial.model.SupportedPlatforms
import com.opensource.desocial.ui.settings.SettingsActivity
import com.opensource.desocial.ui.web.WebAppActivity
import com.opensource.desocial.util.AdConsent
import com.opensource.desocial.util.ShortcutHelper
import com.opensource.desocial.util.formatDuration

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: AppPrefs
    private lateinit var adapter: PlatformAdapter
    private lateinit var sheetBehavior: BottomSheetBehavior<NestedScrollView>

    private var currentSlideOffset = 0f
    private var isStarted = false
    private var lastRenderedProgress = -1
    private var progressAnimator: ValueAnimator? = null
    private var syncSpinAnimator: ObjectAnimator? = null
    private var lastSyncStatus = FilterSyncStatus.IDLE

    private val handler = Handler(Looper.getMainLooper())
    private val timerRefresh = object : Runnable {
        override fun run() {
            renderTimer(animate = true)
            if (shouldKeepRefreshing()) {
                handler.postDelayed(this, 1000L)
            }
        }
    }
    private val cooldownFrameUpdater = object : Runnable {
        override fun run() {
            if (!isStarted) return
            if (!prefs.isInCooldown()) {
                renderTimer(animate = false)
                scheduleTimerRefreshIfNeeded()
                return
            }
            updateCooldownSweep()
            binding.timerProgress.postOnAnimation(this)
        }
    }
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (!AppPrefs.isTimerStateKey(key)) return@OnSharedPreferenceChangeListener
        renderTimer(syncRecovery = false, animate = true)
        scheduleTimerRefreshIfNeeded()
    }
    private val shortcutPinnedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshPinnedShortcuts()
        }
    }
    private val filterSyncListener: (FilterSyncState) -> Unit = { state ->
        renderSyncPill(state)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        prefs = AppPrefs(this)
        if (savedInstanceState != null) {
            currentSlideOffset = savedInstanceState.getFloat(STATE_SLIDE_OFFSET, 0f)
        }
        setupPlatformList()
        setupSocialSheet()

        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        binding.btnManagePlatforms.setOnClickListener { openManageSheet() }
        binding.cardEmptyState.setOnClickListener { openManageSheet() }
        binding.btnSyncFilters.setOnClickListener { FilterSync.syncNow(this) }
        val openTimerInfo = View.OnClickListener {
            if (currentSlideOffset < 0.5f) {
                openSmartTimerSheet()
            }
        }
        binding.timerProgress.setOnClickListener(openTimerInfo)
        binding.expandedTimerLabels.setOnClickListener(openTimerInfo)

        AdConsent.requestConsent(this)
    }

    override fun onStart() {
        super.onStart()
        isStarted = true
        TrustedClock.syncAsync(this)
        FilterSync.addListener(this, filterSyncListener)
        FilterSync.syncOnAppOpen(this)
        prefs.registerListener(prefsListener)
        ContextCompat.registerReceiver(
            this,
            shortcutPinnedReceiver,
            IntentFilter(ACTION_SHORTCUT_PINNED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        refreshPlatforms()
        renderTimer(animate = false)
        scheduleTimerRefreshIfNeeded()
    }

    override fun onResume() {
        super.onResume()
        refreshPinnedShortcuts()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            refreshPinnedShortcuts()
        }
    }

    override fun onStop() {
        super.onStop()
        isStarted = false
        FilterSync.removeListener(filterSyncListener)
        stopSyncSpin()
        prefs.unregisterListener(prefsListener)
        unregisterReceiver(shortcutPinnedReceiver)
        handler.removeCallbacks(timerRefresh)
        binding.timerProgress.removeCallbacks(cooldownFrameUpdater)
        progressAnimator?.cancel()
        progressAnimator = null
    }

    private fun scheduleTimerRefreshIfNeeded() {
        handler.removeCallbacks(timerRefresh)
        binding.timerProgress.removeCallbacks(cooldownFrameUpdater)
        if (!isStarted) return
        if (prefs.isInCooldown()) {
            binding.timerProgress.postOnAnimation(cooldownFrameUpdater)
        } else if (shouldKeepRefreshing()) {
            handler.postDelayed(timerRefresh, 1000L)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putFloat(STATE_SLIDE_OFFSET, currentSlideOffset)
    }

    private fun setupPlatformList() {
        adapter = PlatformAdapter(
            onOpen = { openPlatform(it) },
            onShield = { openShieldSheet(it) },
            onAddShortcut = { pinShortcut(it) }
        )
        binding.recyclerPlatforms.layoutManager = LinearLayoutManager(this)
        binding.recyclerPlatforms.adapter = adapter
    }

    private fun setupSocialSheet() {
        sheetBehavior = BottomSheetBehavior.from(binding.socialSheet)
        sheetBehavior.isHideable = false
        sheetBehavior.skipCollapsed = false

        val timerZonePx = dpToPx(224f).toInt()
        binding.sheetHost.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val hostHeight = v.height
            if (hostHeight > 0) {
                val targetPeek = (hostHeight - timerZonePx).coerceAtLeast(dpToPx(200f).toInt())
                if (sheetBehavior.peekHeight != targetPeek) {
                    sheetBehavior.peekHeight = targetPeek
                }
                syncSlideOffsetFromSheetState()
                applySlideTransition(currentSlideOffset)
            }
        }

        val syncLayout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            syncSlideOffsetFromSheetState()
            applySlideTransition(currentSlideOffset)
        }
        binding.timerProgress.addOnLayoutChangeListener(syncLayout)
        binding.expandedTimerLabels.addOnLayoutChangeListener(syncLayout)

        sheetBehavior.addBottomSheetCallback(object : BottomSheetBehavior.BottomSheetCallback() {
            override fun onStateChanged(bottomSheet: View, newState: Int) {
                if (newState == BottomSheetBehavior.STATE_COLLAPSED) {
                    currentSlideOffset = 0f
                    applySlideTransition(0f)
                } else if (newState == BottomSheetBehavior.STATE_EXPANDED) {
                    currentSlideOffset = 1f
                    applySlideTransition(1f)
                }
            }

            override fun onSlide(bottomSheet: View, slideOffset: Float) {
                currentSlideOffset = slideOffset.coerceIn(0f, 1f)
                applySlideTransition(currentSlideOffset)
            }
        })
    }

    private fun syncSlideOffsetFromSheetState() {
        when (sheetBehavior.state) {
            BottomSheetBehavior.STATE_EXPANDED -> currentSlideOffset = 1f
            BottomSheetBehavior.STATE_COLLAPSED -> currentSlideOffset = 0f
        }
    }

    private fun applySlideTransition(progress: Float) {
        val root = binding.rootContainer
        val ring = binding.timerProgress
        val labels = binding.expandedTimerLabels

        val contentWidth = root.width - root.paddingLeft - root.paddingRight
        if (contentWidth <= 0 || ring.width == 0) return

        val topBarHeight = binding.topBar.height.toFloat()
        val timerZoneHeight = dpToPx(224f)

        val centerX = contentWidth / 2f
        val centerY = topBarHeight + timerZoneHeight / 2f - dpToPx(28f) * progress

        val expandedScale = 1f - 0.18f * progress
        val expandedAlpha = (1f - progress * 1.6f).coerceIn(0f, 1f)
        val expandedVisibility = if (expandedAlpha > 0.01f) View.VISIBLE else View.INVISIBLE

        ring.scaleX = expandedScale
        ring.scaleY = expandedScale
        ring.translationX = centerX - ring.width / 2f
        ring.translationY = centerY - ring.height / 2f
        ring.alpha = expandedAlpha
        ring.visibility = expandedVisibility

        labels.scaleX = expandedScale
        labels.scaleY = expandedScale
        labels.translationX = centerX - labels.width / 2f
        labels.translationY = centerY - labels.height / 2f
        labels.alpha = expandedAlpha
        labels.visibility = expandedVisibility
    }

    private fun renderSyncPill(state: FilterSyncState) {
        val isSyncing = state.status == FilterSyncStatus.SYNCING
        val wasSyncing = lastSyncStatus == FilterSyncStatus.SYNCING
        lastSyncStatus = state.status

        val targetVisibility = if (isSyncing) View.VISIBLE else View.GONE
        if (binding.txtSyncPillLabel.visibility != targetVisibility) {
            TransitionManager.beginDelayedTransition(
                binding.topBar,
                AutoTransition().apply { duration = 180L },
            )
            binding.txtSyncPillLabel.visibility = targetVisibility
            val padStart = dpToPx(10f).toInt()
            val padEnd = dpToPx(if (isSyncing) 12f else 10f).toInt()
            binding.syncPillContent.setPadding(padStart, 0, padEnd, 0)
        }

        if (isSyncing) {
            startSyncSpin()
        } else {
            stopSyncSpin()
            if (wasSyncing && state.isManual) {
                val toastRes = when (state.status) {
                    FilterSyncStatus.UPDATED -> R.string.sync_toast_updated
                    FilterSyncStatus.ALREADY_UPDATED -> R.string.sync_toast_up_to_date
                    FilterSyncStatus.FAILED -> R.string.sync_toast_failed
                    else -> null
                }
                if (toastRes != null) {
                    Toast.makeText(this, toastRes, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun startSyncSpin() {
        if (syncSpinAnimator?.isRunning == true) return
        syncSpinAnimator = ObjectAnimator.ofFloat(binding.imgSyncIcon, View.ROTATION, 0f, 360f).apply {
            duration = 900L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            start()
        }
    }

    private fun stopSyncSpin() {
        syncSpinAnimator?.cancel()
        syncSpinAnimator = null
        binding.imgSyncIcon.rotation = 0f
    }

    private fun refreshPlatforms() {
        val enabled = prefs.enabledPlatformIds
        val visible = SupportedPlatforms.all.filter { it.id in enabled }
        adapter.submitList(visible, ShortcutHelper.pinnedPlatformIds(this))

        val hasItems = visible.isNotEmpty()
        binding.cardEmptyState.visibility = if (hasItems) View.GONE else View.VISIBLE
        binding.recyclerPlatforms.visibility = if (hasItems) View.VISIBLE else View.GONE
    }

    private fun refreshPinnedShortcuts() {
        adapter.updatePinnedIds(ShortcutHelper.pinnedPlatformIds(this))
    }

    private fun shouldKeepRefreshing(): Boolean {
        return prefs.isInCooldown() ||
            prefs.isTimerPaused() ||
            prefs.remainingSeconds < prefs.timerLimitSeconds ||
            AppPrefs.hasActiveConsumingWebApp()
    }

    private fun renderTimer(syncRecovery: Boolean = true, animate: Boolean = false) {
        if (syncRecovery) {
            prefs.syncAutoRecovery()
        } else {
            prefs.syncCooldown()
            prefs.syncPause()
        }

        val progress: Int
        val formatted: String
        val color: Int
        val statusRes: Int?

        when {
            prefs.isInCooldown() -> {
                val remainingMs = prefs.cooldownRemainingMs()
                val totalMs = (prefs.cooldownDurationSeconds.coerceAtLeast(1) * 1000L).toFloat()
                progress = ((remainingMs / totalMs) * PROGRESS_MAX).toInt().coerceIn(0, PROGRESS_MAX)
                formatted = formatDuration(((remainingMs + 999L) / 1000L).toInt())
                color = ContextCompat.getColor(this, R.color.cooldown_accent)
                statusRes = R.string.timer_in_cooldown
            }
            prefs.isTimerPaused() -> {
                progress = PROGRESS_MAX
                formatted = getString(R.string.timer_paused)
                color = ContextCompat.getColor(this, R.color.timer_paused)
                statusRes = null
            }
            else -> {
                val remaining = prefs.remainingSeconds
                val limit = prefs.timerLimitSeconds.coerceAtLeast(1)
                val ratio = (remaining.toFloat() / limit).coerceIn(0f, 1f)
                progress = (ratio * PROGRESS_MAX).toInt()
                formatted = formatDuration(remaining)
                val colorRes = when {
                    ratio > 0.5f -> R.color.timer_green
                    ratio >= 0.25f -> R.color.timer_yellow
                    else -> R.color.timer_red
                }
                color = ContextCompat.getColor(this, colorRes)
                statusRes = R.string.timer_remaining
            }
        }

        binding.timerProgress.setIndicatorColor(color)

        val shouldSweep = animate && !prefs.isInCooldown() && lastRenderedProgress >= 0 && lastRenderedProgress != progress
        if (shouldSweep) {
            animateRingProgress(progress)
        } else if (!animate || prefs.isInCooldown() || lastRenderedProgress != progress) {
            progressAnimator?.cancel()
            progressAnimator = null
            binding.timerProgress.progress = progress
        }
        lastRenderedProgress = progress

        val statusVisibility = if (statusRes != null) View.VISIBLE else View.GONE
        val labelsChanged = binding.txtTimerValue.text != formatted || binding.txtTimerStatus.visibility != statusVisibility
        binding.txtTimerValue.text = formatted
        binding.txtTimerStatus.visibility = statusVisibility
        if (statusRes != null) {
            binding.txtTimerStatus.setText(statusRes)
        }
        if (labelsChanged) {
            binding.expandedTimerLabels.post { applySlideTransition(currentSlideOffset) }
        }
    }

    private fun updateCooldownSweep() {
        val remainingMs = prefs.cooldownRemainingMs()
        val totalMs = (prefs.cooldownDurationSeconds.coerceAtLeast(1) * 1000L).toFloat()
        val progress = ((remainingMs / totalMs) * PROGRESS_MAX).toInt().coerceIn(0, PROGRESS_MAX)
        val formatted = formatDuration(((remainingMs + 999L) / 1000L).toInt())

        progressAnimator?.cancel()
        progressAnimator = null
        binding.timerProgress.progress = progress
        lastRenderedProgress = progress

        if (binding.txtTimerValue.text != formatted) {
            binding.txtTimerValue.text = formatted
            binding.expandedTimerLabels.post { applySlideTransition(currentSlideOffset) }
        }
    }

    private fun animateRingProgress(target: Int) {
        val start = binding.timerProgress.progress
        progressAnimator?.cancel()
        progressAnimator = ValueAnimator.ofInt(start, target).apply {
            duration = 950L
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                val value = anim.animatedValue as Int
                binding.timerProgress.progress = value
            }
            start()
        }
    }

    private fun openSmartTimerSheet() {
        if (supportFragmentManager.findFragmentByTag("smart_timer") != null) return
        SmartTimerSheet().show(supportFragmentManager, "smart_timer")
    }

    private fun openManageSheet() {
        val sheet = ManagePlatformsSheet()
        sheet.onChanged = { refreshPlatforms() }
        sheet.show(supportFragmentManager, "manage_platforms")
    }

    private fun openShieldSheet(platform: Platform) {
        ShieldSheet.newInstance(platform.id).show(supportFragmentManager, "shield")
    }

    private fun openPlatform(platform: Platform) {
        startActivity(WebAppActivity.createIntent(this, platform.id, separateWindow = false))
    }

    private fun pinShortcut(platform: Platform) {
        if (platform.id in ShortcutHelper.pinnedPlatformIds(this)) {
            refreshPinnedShortcuts()
            Toast.makeText(this, R.string.shortcut_already_added, Toast.LENGTH_SHORT).show()
            return
        }
        val callbackIntent = Intent(ACTION_SHORTCUT_PINNED).setPackage(packageName)
        val callback = PendingIntent.getBroadcast(
            this,
            platform.id.hashCode(),
            callbackIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        ).intentSender
        val requested = ShortcutHelper.pinPlatformShortcut(this, platform, callback)
        val messageRes = if (requested) R.string.shortcut_added else R.string.shortcut_unsupported
        Toast.makeText(this, messageRes, Toast.LENGTH_SHORT).show()
    }

    private fun dpToPx(dp: Float): Float = dp * resources.displayMetrics.density

    companion object {
        private const val PROGRESS_MAX = 10_000
        private const val STATE_SLIDE_OFFSET = "slide_offset"
        private const val ACTION_SHORTCUT_PINNED = "com.opensource.desocial.ACTION_SHORTCUT_PINNED"
    }
}
