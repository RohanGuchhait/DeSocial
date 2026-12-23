package com.opensource.desocial.ui.main

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.opensource.desocial.R
import com.opensource.desocial.data.AppPrefs
import com.opensource.desocial.data.FilterSync
import com.opensource.desocial.data.TrustedClock
import com.opensource.desocial.databinding.ActivityMainBinding
import com.opensource.desocial.databinding.PageSmartTimerBinding
import com.opensource.desocial.databinding.PageTaskBoardBinding
import com.opensource.desocial.databinding.SheetActiveRecoveryIntroBinding
import com.opensource.desocial.model.Platform
import com.opensource.desocial.model.ShieldFilters
import com.opensource.desocial.model.SupportedPlatforms
import com.opensource.desocial.ui.settings.PremiumActivity
import com.opensource.desocial.ui.settings.SettingsActivity
import com.opensource.desocial.ui.web.WebAppActivity
import com.opensource.desocial.util.AdConsent
import com.opensource.desocial.util.ShortcutHelper
import com.opensource.desocial.util.formatDuration
import com.opensource.desocial.util.formatPauseDuration

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var timerPageBinding: PageSmartTimerBinding
    private lateinit var taskPageBinding: PageTaskBoardBinding
    private lateinit var headerPagerAdapter: HeaderPagerAdapter
    private lateinit var headerSnapHelper: PagerSnapHelper
    private lateinit var prefs: AppPrefs
    private lateinit var adapter: PlatformAdapter
    private lateinit var sheetBehavior: BottomSheetBehavior<NestedScrollView>

    private var currentSlideOffset = 0f
    private var currentHeaderPage = 0
    private var taskBoardEnabled = false
    private var isStarted = false
    private var lastRenderedProgress = -1
    private var lastIndicatorColor: Int? = null
    private var progressAnimator: ValueAnimator? = null
    private var guideColorAnimator: ValueAnimator? = null
    private var pendingAutoSwipeToTasks = false
    private var pendingGuideCelebration = false
    private var isCelebratingGuide = false

    private val handler = Handler(Looper.getMainLooper())
    private val autoSwipeToTasksRunnable = Runnable {
        if (isStarted && taskBoardEnabled) {
            snapHeaderToPage(1, animate = true)
        }
    }
    private val guideCrossfadeRunnable = Runnable {
        if (!isCelebratingGuide) return@Runnable
        taskPageBinding.guideChecklistContent.animate()
            .alpha(0f)
            .setDuration(200L)
            .start()

        val done = taskPageBinding.guideDoneOverlay
        done.visibility = View.VISIBLE
        done.alpha = 0f
        done.scaleX = 0.84f
        done.scaleY = 0.84f
        done.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(320L)
            .setInterpolator(OvershootInterpolator(1.2f))
            .start()

        val card = taskPageBinding.cardQuickGuide
        val surfaceColor = ContextCompat.getColor(this, R.color.surface_card)
        val greenColor = ContextCompat.getColor(this, R.color.timer_green)
        val targetCardColor = ColorUtils.blendARGB(surfaceColor, greenColor, 0.16f)
        guideColorAnimator?.cancel()
        guideColorAnimator = ValueAnimator.ofObject(ArgbEvaluator(), surfaceColor, targetCardColor).apply {
            duration = 320L
            addUpdateListener { anim ->
                card.setCardBackgroundColor(anim.animatedValue as Int)
            }
            start()
        }

        handler.postDelayed(guideExitRunnable, 950L)
    }
    private val guideExitRunnable = Runnable {
        if (!isCelebratingGuide) return@Runnable
        snapHeaderToPage(0, animate = true)
        handler.postDelayed(guideHideBoardRunnable, 360L)
    }
    private val guideHideBoardRunnable = Runnable {
        finishGuideCelebration()
    }
    private val timerRefresh = object : Runnable {
        override fun run() {
            renderActiveRecoveryButton()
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
            timerPageBinding.timerProgress.postOnAnimation(this)
        }
    }
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (!AppPrefs.isTimerStateKey(key)) return@OnSharedPreferenceChangeListener
        renderActiveRecoveryButton()
        renderTimer(syncRecovery = false, animate = true)
        scheduleTimerRefreshIfNeeded()
    }
    private val shortcutPinnedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val platformId = intent?.getStringExtra(EXTRA_PINNED_PLATFORM_ID)
            if (!platformId.isNullOrEmpty()) {
                prefs.clearShortcutPinAttempts(platformId)
            }
            completeGuideTask { prefs.guideDoneHome = true }
            refreshPinnedShortcuts()
        }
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
        setupHeaderPager()
        setupSocialSheet()

        binding.btnActiveRecovery.setOnClickListener {
            onActiveRecoveryIconClicked()
        }

        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        binding.btnManagePlatforms.setOnClickListener { openManageSheet() }
        binding.cardEmptyState.setOnClickListener { openManageSheet() }
        val openTimerInfo = View.OnClickListener {
            if (currentSlideOffset < 0.5f) {
                openSmartTimerSheet()
            }
        }
        timerPageBinding.timerProgress.setOnClickListener(openTimerInfo)
        timerPageBinding.timerLabels.setOnClickListener(openTimerInfo)

        AdConsent.requestConsent(this)
    }

    override fun onStart() {
        super.onStart()
        isStarted = true
        TrustedClock.syncAsync(this)
        FilterSync.syncOnAppOpen(this)
        ContextCompat.registerReceiver(
            this,
            shortcutPinnedReceiver,
            IntentFilter(ACTION_SHORTCUT_PINNED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        refreshPlatforms()
        renderActiveRecoveryButton()
        renderTimer(animate = false)
        prefs.registerListener(prefsListener)
        scheduleTimerRefreshIfNeeded()
    }

    private fun renderActiveRecoveryButton() {
        val active = prefs.isActiveRecoveryEnabled
        val tint = ContextCompat.getColor(
            this,
            if (active) R.color.timer_green else R.color.text_secondary,
        )
        binding.imgActiveRecovery.imageTintList = ColorStateList.valueOf(tint)

        val showTrialTime = prefs.isActiveRecoveryPreviewActive()
        if (showTrialTime) {
            val padH = (12 * resources.displayMetrics.density).toInt()
            binding.activeRecoveryPillContent.setPadding(padH, 0, padH, 0)
            binding.txtActiveRecoveryTrial.text =
                formatPauseDuration(prefs.activeRecoveryPreviewRemainingSeconds())
            binding.txtActiveRecoveryTrial.visibility = View.VISIBLE
        } else {
            binding.activeRecoveryPillContent.setPadding(0, 0, 0, 0)
            binding.txtActiveRecoveryTrial.visibility = View.GONE
        }
    }

    private fun onActiveRecoveryIconClicked() {
        if (prefs.isInCooldown()) {
            Toast.makeText(this, R.string.settings_locked_cooldown, Toast.LENGTH_SHORT).show()
            return
        }
        val unlocked = prefs.isActiveRecoveryUnlocked()
        val canPreview = prefs.canStartActiveRecoveryPreview()
        if (!unlocked) {
            if (canPreview) {
                showActiveRecoveryIntroSheet()
            } else {
                startActivity(Intent(this, PremiumActivity::class.java))
            }
            return
        }
        prefs.setActiveRecoveryEnabled(!prefs.isActiveRecoveryEnabled)
        renderActiveRecoveryButton()
    }

    private fun showActiveRecoveryIntroSheet() {
        val dialog = BottomSheetDialog(this)
        val sheetBinding = SheetActiveRecoveryIntroBinding.inflate(layoutInflater)
        dialog.setContentView(sheetBinding.root)

        sheetBinding.badgeTrial.visibility = View.VISIBLE
        sheetBinding.txtEnableLabel.setText(R.string.active_recovery_try_free)

        sheetBinding.btnEnable.setOnClickListener {
            if (prefs.startActiveRecoveryPreview()) {
                Toast.makeText(this, R.string.premium_preview_started, Toast.LENGTH_SHORT).show()
            }
            prefs.setActiveRecoveryEnabled(true)
            renderActiveRecoveryButton()
            dialog.dismiss()
        }
        dialog.show()
    }

    override fun onResume() {
        super.onResume()
        refreshPinnedShortcuts()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            refreshPinnedShortcuts()
            runAutoSwipeToTasksIfPending()
            playGuideCelebrationIfPending()
        }
    }

    override fun onStop() {
        super.onStop()
        isStarted = false
        prefs.unregisterListener(prefsListener)
        unregisterReceiver(shortcutPinnedReceiver)
        handler.removeCallbacks(timerRefresh)
        handler.removeCallbacks(autoSwipeToTasksRunnable)
        handler.removeCallbacks(guideCrossfadeRunnable)
        handler.removeCallbacks(guideExitRunnable)
        handler.removeCallbacks(guideHideBoardRunnable)
        timerPageBinding.timerProgress.removeCallbacks(cooldownFrameUpdater)
        progressAnimator?.cancel()
        progressAnimator = null
        guideColorAnimator?.cancel()
        guideColorAnimator = null
        taskPageBinding.cardQuickGuide.animate().cancel()
        taskPageBinding.pillGuideProgress.animate().cancel()
        taskPageBinding.guideChecklistContent.animate().cancel()
        taskPageBinding.guideDoneOverlay.animate().cancel()
        if (isCelebratingGuide) {
            finishGuideCelebration()
        }
        if (lastRenderedProgress >= 0) {
            timerPageBinding.timerProgress.progress = lastRenderedProgress
        }
    }

    private fun scheduleTimerRefreshIfNeeded() {
        handler.removeCallbacks(timerRefresh)
        timerPageBinding.timerProgress.removeCallbacks(cooldownFrameUpdater)
        if (!isStarted) return
        if (prefs.isInCooldown()) {
            timerPageBinding.timerProgress.postOnAnimation(cooldownFrameUpdater)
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
        (binding.recyclerPlatforms.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
        binding.recyclerPlatforms.adapter = adapter
    }

    private fun setupHeaderPager() {
        timerPageBinding = PageSmartTimerBinding.inflate(layoutInflater)
        taskPageBinding = PageTaskBoardBinding.inflate(layoutInflater)

        headerPagerAdapter = HeaderPagerAdapter(timerPageBinding.root, taskPageBinding.root)
        val layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.timerPager.layoutManager = layoutManager
        binding.timerPager.adapter = headerPagerAdapter
        binding.timerPager.setItemViewCacheSize(2)
        binding.timerPager.itemAnimator = null

        headerSnapHelper = PagerSnapHelper()
        headerSnapHelper.attachToRecyclerView(binding.timerPager)

        binding.timerPager.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (!taskBoardEnabled) return
                val snapped = headerSnapHelper.findSnapView(layoutManager) ?: return
                val pos = layoutManager.getPosition(snapped)
                if (pos in 0..1 && pos != currentHeaderPage) {
                    currentHeaderPage = pos
                    updatePagerDots(pos)
                }
            }
        })

        binding.dotTimer.setOnClickListener { snapHeaderToPage(0, animate = true) }
        binding.dotTasks.setOnClickListener { snapHeaderToPage(1, animate = true) }

        taskPageBinding.rowGuideShield.setOnClickListener {
            highlightGuideTarget(R.id.btnFilters)
        }
        taskPageBinding.rowGuideOpen.setOnClickListener {
            highlightGuideTarget(null)
        }
        taskPageBinding.rowGuideHome.setOnClickListener {
            highlightGuideTarget(R.id.btnShortcut)
        }
    }

    private fun highlightGuideTarget(targetViewId: Int?) {
        val firstCard = binding.recyclerPlatforms.findViewHolderForAdapterPosition(0)?.itemView ?: return
        val target = if (targetViewId != null) {
            firstCard.findViewById<View>(targetViewId) ?: firstCard
        } else {
            firstCard
        }
        val peakScale = if (targetViewId != null) 1.12f else 1.04f
        target.animate().cancel()
        target.scaleX = 1f
        target.scaleY = 1f
        target.animate()
            .scaleX(peakScale)
            .scaleY(peakScale)
            .setDuration(130L)
            .withEndAction {
                target.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(220L)
                    .setInterpolator(OvershootInterpolator(1.4f))
                    .start()
            }
            .start()
    }

    private fun snapHeaderToPage(page: Int, animate: Boolean) {
        val clamped = if (taskBoardEnabled) page.coerceIn(0, 1) else 0
        currentHeaderPage = clamped
        updatePagerDots(clamped)
        if (animate) {
            binding.timerPager.smoothScrollToPosition(clamped)
        } else {
            binding.timerPager.scrollToPosition(clamped)
        }
    }

    private fun updatePagerDots(activePage: Int) {
        val activeWidth = dpToPx(14f).toInt()
        val inactiveWidth = dpToPx(5f).toInt()
        val activeColor = ContextCompat.getColor(this, R.color.text_primary)
        val inactiveColor = ContextCompat.getColor(this, R.color.divider)

        binding.dotTimer.layoutParams = binding.dotTimer.layoutParams.apply {
            width = if (activePage == 0) activeWidth else inactiveWidth
        }
        binding.dotTimer.setCardBackgroundColor(if (activePage == 0) activeColor else inactiveColor)

        binding.dotTasks.layoutParams = binding.dotTasks.layoutParams.apply {
            width = if (activePage == 1) activeWidth else inactiveWidth
        }
        binding.dotTasks.setCardBackgroundColor(if (activePage == 1) activeColor else inactiveColor)
    }

    private fun setupSocialSheet() {
        sheetBehavior = BottomSheetBehavior.from(binding.socialSheet)
        sheetBehavior.isHideable = false
        sheetBehavior.skipCollapsed = false

        val timerZonePx = dpToPx(232f).toInt()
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
        if (sheetBehavior.state == BottomSheetBehavior.STATE_EXPANDED) {
            currentSlideOffset = 1f
        } else if (sheetBehavior.state == BottomSheetBehavior.STATE_COLLAPSED) {
            currentSlideOffset = 0f
        }
    }

    private fun applySlideTransition(progress: Float) {
        val header = binding.timerHeaderZone
        if (header.width == 0) return

        val expandedScale = 1f - 0.18f * progress
        val expandedAlpha = (1f - progress * 1.6f).coerceIn(0f, 1f)
        val expandedVisibility = if (expandedAlpha > 0.01f) View.VISIBLE else View.INVISIBLE

        header.scaleX = expandedScale
        header.scaleY = expandedScale
        header.translationY = -dpToPx(28f) * progress
        header.alpha = expandedAlpha
        header.visibility = expandedVisibility
    }

    private fun refreshPlatforms() {
        val enabled = prefs.enabledPlatformIds
        val visible = SupportedPlatforms.all.filter { it.id in enabled }
        val filterCounts = visible.associate { platform ->
            val count = ShieldFilters.sectionsFor(platform.id)
                .sumOf { section -> section.filters.count { prefs.isFilterEnabled(it.id) } }
            platform.id to count
        }
        val pinnedIds = ShortcutHelper.pinnedPlatformIds(this)
        pinnedIds.forEach { prefs.clearShortcutPinAttempts(it) }
        adapter.submitList(visible, pinnedIds, filterCounts)
        ShortcutHelper.syncDynamicShortcuts(this, visible)

        val hasItems = visible.isNotEmpty()
        binding.cardEmptyState.visibility = if (hasItems) View.GONE else View.VISIBLE
        binding.recyclerPlatforms.visibility = if (hasItems) View.VISIBLE else View.GONE
        binding.btnManagePlatforms.visibility = if (hasItems) View.VISIBLE else View.GONE
        refreshQuickGuide()
    }

    private fun refreshPinnedShortcuts() {
        val pinnedIds = ShortcutHelper.pinnedPlatformIds(this)
        pinnedIds.forEach { prefs.clearShortcutPinAttempts(it) }
        adapter.updatePinnedIds(pinnedIds)
    }

    private fun completeGuideTask(deferCelebration: Boolean = false, markDone: () -> Unit) {
        val wasCompleted = prefs.isQuickGuideCompleted()
        markDone()
        if (!wasCompleted && prefs.isQuickGuideCompleted() && taskBoardEnabled) {
            pendingGuideCelebration = true
            renderGuideRows(doneShield = true, doneOpen = true, doneHome = true)
            if (!deferCelebration && hasWindowFocus()) {
                playGuideCelebrationIfPending()
            }
        } else {
            refreshQuickGuide()
        }
    }

    private fun refreshQuickGuide() {
        if (pendingGuideCelebration || isCelebratingGuide) return
        val hasApps = prefs.enabledPlatformIds.isNotEmpty()
        val visible = hasApps && prefs.shouldShowQuickGuide()
        if (!visible) {
            pendingAutoSwipeToTasks = false
            taskBoardEnabled = false
            headerPagerAdapter.setShowTaskBoard(false)
            binding.pagerDots.visibility = View.GONE
            snapHeaderToPage(0, animate = false)
            return
        }

        taskBoardEnabled = true
        headerPagerAdapter.setShowTaskBoard(true)
        binding.pagerDots.visibility = View.VISIBLE
        resetGuideCardVisuals()
        renderGuideRows(
            doneShield = prefs.guideDoneShield,
            doneOpen = prefs.guideDoneOpen,
            doneHome = prefs.guideDoneHome,
        )
        updatePagerDots(currentHeaderPage)

        if (!prefs.guideAutoSwiped) {
            prefs.guideAutoSwiped = true
            pendingAutoSwipeToTasks = true
            if (hasWindowFocus()) {
                runAutoSwipeToTasksIfPending()
            }
        }
    }

    private fun runAutoSwipeToTasksIfPending() {
        if (!pendingAutoSwipeToTasks || !isStarted || !taskBoardEnabled) return
        pendingAutoSwipeToTasks = false
        handler.removeCallbacks(autoSwipeToTasksRunnable)
        handler.postDelayed(autoSwipeToTasksRunnable, 260L)
    }

    private fun renderGuideRows(doneShield: Boolean, doneOpen: Boolean, doneHome: Boolean) {
        val completedCount = listOf(doneShield, doneOpen, doneHome).count { it }
        taskPageBinding.txtGuideProgress.text = getString(R.string.guide_progress, completedCount)
        applyGuideRowState(taskPageBinding.imgGuideShieldIcon, taskPageBinding.txtGuideShieldTitle, R.drawable.ic_shield, doneShield)
        applyGuideRowState(taskPageBinding.imgGuideOpenIcon, taskPageBinding.txtGuideOpenTitle, R.drawable.ic_open_in_new, doneOpen)
        applyGuideRowState(taskPageBinding.imgGuideHomeIcon, taskPageBinding.txtGuideHomeTitle, R.drawable.ic_add_to_home, doneHome)
    }

    private fun applyGuideRowState(icon: ImageView, titleView: View, defaultIconRes: Int, done: Boolean) {
        icon.setImageResource(if (done) R.drawable.ic_check_circle else defaultIconRes)
        icon.imageTintList = ColorStateList.valueOf(
            ContextCompat.getColor(this, if (done) R.color.timer_green else R.color.text_primary)
        )
        titleView.alpha = if (done) 0.55f else 1f
    }

    private fun playGuideCelebrationIfPending() {
        if (!pendingGuideCelebration || isCelebratingGuide || !isStarted) return
        pendingGuideCelebration = false
        isCelebratingGuide = true

        if (currentHeaderPage != 1) {
            snapHeaderToPage(1, animate = true)
        }

        val greenColor = ContextCompat.getColor(this, R.color.timer_green)
        taskPageBinding.pillGuideProgress.setCardBackgroundColor(greenColor)
        taskPageBinding.txtGuideProgress.setTextColor(ContextCompat.getColor(this, R.color.on_accent))
        taskPageBinding.pillGuideProgress.scaleX = 0.85f
        taskPageBinding.pillGuideProgress.scaleY = 0.85f
        taskPageBinding.pillGuideProgress.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(260L)
            .setInterpolator(OvershootInterpolator(1.6f))
            .start()

        handler.removeCallbacks(guideCrossfadeRunnable)
        handler.removeCallbacks(guideExitRunnable)
        handler.removeCallbacks(guideHideBoardRunnable)
        handler.postDelayed(guideCrossfadeRunnable, 320L)
    }

    private fun finishGuideCelebration() {
        isCelebratingGuide = false
        pendingGuideCelebration = false
        resetGuideCardVisuals()
        taskBoardEnabled = false
        headerPagerAdapter.setShowTaskBoard(false)
        binding.pagerDots.visibility = View.GONE
        snapHeaderToPage(0, animate = false)
    }

    private fun resetGuideCardVisuals() {
        taskPageBinding.cardQuickGuide.setCardBackgroundColor(ContextCompat.getColor(this, R.color.surface_card))
        taskPageBinding.pillGuideProgress.scaleX = 1f
        taskPageBinding.pillGuideProgress.scaleY = 1f
        taskPageBinding.pillGuideProgress.setCardBackgroundColor(ContextCompat.getColor(this, R.color.surface_tonal))
        taskPageBinding.txtGuideProgress.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
        taskPageBinding.guideChecklistContent.alpha = 1f
        taskPageBinding.guideDoneOverlay.visibility = View.GONE
        taskPageBinding.guideDoneOverlay.alpha = 1f
        taskPageBinding.guideDoneOverlay.scaleX = 1f
        taskPageBinding.guideDoneOverlay.scaleY = 1f
    }

    private fun shouldKeepRefreshing(): Boolean {
        return prefs.isInCooldown() ||
            prefs.isTimerPaused() ||
            prefs.isActiveRecoveryPreviewActive() ||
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

        val inCooldown = prefs.isInCooldown()
        val progress: Int
        val formatted: String
        val color: Int
        val subLabel: String

        when {
            inCooldown -> {
                val remainingMs = prefs.cooldownRemainingMs()
                val totalMs = (prefs.cooldownDurationSeconds.coerceAtLeast(1) * 1000L).toFloat()
                progress = ((remainingMs / totalMs) * PROGRESS_MAX).toInt().coerceIn(0, PROGRESS_MAX)
                formatted = formatDuration(((remainingMs + 999L) / 1000L).toInt())
                color = ContextCompat.getColor(this, R.color.cooldown_accent)
                subLabel = getString(R.string.cooldown_label)
            }
            prefs.isTimerPaused() -> {
                progress = PROGRESS_MAX
                formatted = getString(R.string.timer_paused)
                color = ContextCompat.getColor(this, R.color.timer_paused)
                subLabel = formatPauseDuration(prefs.pauseRemainingSeconds())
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
                subLabel = getString(R.string.timer_tap_for_info)
            }
        }

        if (lastIndicatorColor != color) {
            timerPageBinding.timerProgress.setIndicatorColor(color)
            lastIndicatorColor = color
        }

        val isAnimating = progressAnimator?.isRunning == true
        val needsProgressUpdate = lastRenderedProgress != progress ||
            (!isAnimating && timerPageBinding.timerProgress.progress != progress)
        val shouldSweep = animate && !inCooldown && lastRenderedProgress >= 0 && needsProgressUpdate
        if (shouldSweep) {
            animateRingProgress(progress)
        } else if (!animate || inCooldown || needsProgressUpdate) {
            progressAnimator?.cancel()
            progressAnimator = null
            timerPageBinding.timerProgress.progress = progress
        }
        lastRenderedProgress = progress

        timerPageBinding.txtTimerValue.text = formatted
        timerPageBinding.txtTimerSubLabel.text = subLabel
    }

    private fun updateCooldownSweep() {
        val remainingMs = prefs.cooldownRemainingMs()
        val totalMs = (prefs.cooldownDurationSeconds.coerceAtLeast(1) * 1000L).toFloat()
        val progress = ((remainingMs / totalMs) * PROGRESS_MAX).toInt().coerceIn(0, PROGRESS_MAX)
        val formatted = formatDuration(((remainingMs + 999L) / 1000L).toInt())

        progressAnimator?.cancel()
        progressAnimator = null
        timerPageBinding.timerProgress.progress = progress
        lastRenderedProgress = progress

        if (timerPageBinding.txtTimerValue.text != formatted) {
            timerPageBinding.txtTimerValue.text = formatted
        }
    }

    private fun animateRingProgress(target: Int) {
        val start = timerPageBinding.timerProgress.progress
        progressAnimator?.cancel()
        progressAnimator = ValueAnimator.ofInt(start, target).apply {
            duration = 950L
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                val value = anim.animatedValue as Int
                timerPageBinding.timerProgress.progress = value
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
        completeGuideTask(deferCelebration = true) { prefs.guideDoneShield = true }
        ShieldSheet.newInstance(platform.id).apply {
            onDismissed = { refreshPlatforms() }
        }.show(supportFragmentManager, "shield")
    }

    private fun openPlatform(platform: Platform) {
        completeGuideTask(deferCelebration = true) { prefs.guideDoneOpen = true }
        startActivity(WebAppActivity.createIntent(this, platform.id))
    }

    private fun pinShortcut(platform: Platform) {
        val alreadyPinned = platform.id in ShortcutHelper.pinnedPlatformIds(this)
        if (!alreadyPinned && (!ShortcutHelper.isPinSupported(this) || prefs.getShortcutPinAttempts(platform.id) >= 2)) {
            showShortcutBlockedDialog(platform)
            return
        }

        if (supportFragmentManager.findFragmentByTag("add_shortcut") != null) return
        AddShortcutSheet.newInstance(platform.id, alreadyPinned).apply {
            onConfirm = { target, label, iconBitmap ->
                if (alreadyPinned) {
                    ShortcutHelper.updatePinnedShortcut(this@MainActivity, target, label, iconBitmap)
                    prefs.clearShortcutPinAttempts(target.id)
                    completeGuideTask { prefs.guideDoneHome = true }
                    refreshPinnedShortcuts()
                    Toast.makeText(this@MainActivity, R.string.shortcut_updated, Toast.LENGTH_SHORT).show()
                } else {
                    requestPinShortcutNow(target, label, iconBitmap)
                }
            }
        }.show(supportFragmentManager, "add_shortcut")
    }

    private fun requestPinShortcutNow(platform: Platform, label: String, iconBitmap: Bitmap) {
        val callbackIntent = Intent(ACTION_SHORTCUT_PINNED)
            .setPackage(packageName)
            .putExtra(EXTRA_PINNED_PLATFORM_ID, platform.id)
        val callback = PendingIntent.getBroadcast(
            this,
            platform.id.hashCode(),
            callbackIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        ).intentSender
        val requested = ShortcutHelper.pinPlatformShortcut(
            context = this,
            platform = platform,
            label = label,
            iconBitmap = iconBitmap,
            callback = callback,
        )
        if (requested) {
            prefs.incrementShortcutPinAttempts(platform.id)
            Toast.makeText(this, R.string.shortcut_added, Toast.LENGTH_SHORT).show()
        } else {
            showShortcutBlockedDialog(platform)
        }
    }

    private fun showShortcutBlockedDialog(platform: Platform) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.shortcut_blocked_title)
            .setMessage(R.string.shortcut_blocked_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.shortcut_open_settings) { _, _ ->
                prefs.clearShortcutPinAttempts(platform.id)
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", packageName, null)
                }
                startActivity(intent)
            }
            .show()
    }

    private fun dpToPx(dp: Float): Float = dp * resources.displayMetrics.density

    private class HeaderPagerAdapter(
        private val timerPage: View,
        private val taskPage: View,
    ) : RecyclerView.Adapter<HeaderPagerAdapter.PageHolder>() {

        private var showTaskBoard = false

        fun setShowTaskBoard(show: Boolean) {
            if (showTaskBoard == show) return
            showTaskBoard = show
            if (show) {
                notifyItemInserted(1)
            } else {
                notifyItemRemoved(1)
            }
        }

        override fun getItemCount(): Int = if (showTaskBoard) 2 else 1

        override fun getItemViewType(position: Int): Int = position

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
            val view = if (viewType == 0) timerPage else taskPage
            (view.parent as? ViewGroup)?.removeView(view)
            view.layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            return PageHolder(view)
        }

        override fun onBindViewHolder(holder: PageHolder, position: Int) = Unit

        class PageHolder(view: View) : RecyclerView.ViewHolder(view)
    }

    companion object {
        private const val PROGRESS_MAX = 10_000
        private const val STATE_SLIDE_OFFSET = "slide_offset"
        private const val ACTION_SHORTCUT_PINNED = "com.opensource.desocial.ACTION_SHORTCUT_PINNED"
        private const val EXTRA_PINNED_PLATFORM_ID = "pinned_platform_id"
    }
}
