package com.opensource.desocial.ui.settings

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ImageSpan
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toDrawable
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.ImageViewCompat
import kotlin.math.roundToInt
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.ShapeAppearanceModel
import com.opensource.desocial.AppLinks
import com.opensource.desocial.R
import com.opensource.desocial.data.AppPrefs
import com.opensource.desocial.data.FilterSync
import com.opensource.desocial.data.FilterSyncState
import com.opensource.desocial.data.FilterSyncStatus
import com.opensource.desocial.data.WebsiteThemeMode
import com.opensource.desocial.databinding.ActivitySettingsBinding
import com.opensource.desocial.databinding.ItemSettingSegmentBinding
import com.opensource.desocial.ui.main.AllowedChannelsSheet
import com.opensource.desocial.util.AdConsent
import com.opensource.desocial.util.formatPauseDuration

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: AppPrefs

    private var updatingSwitch = false
    private var aboutTapCount = 0
    private var activeToast: Toast? = null
    private var activeSpeedPopup: PopupWindow? = null
    private var syncSpinAnimator: ObjectAnimator? = null
    private val handler = Handler(Looper.getMainLooper())
    private val filterSyncListener: (FilterSyncState) -> Unit = { state ->
        renderSyncFiltersRow(state)
    }
    private val statusRefresh = object : Runnable {
        override fun run() {
            renderPremiumCard()
            renderSmartTimerProControls()
            renderTestTimerState()
            if (prefs.isInCooldown() || prefs.isActiveRecoveryPreviewActive()) {
                handler.postDelayed(this, 1000L)
            }
        }
    }
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (!AppPrefs.isTimerStateKey(key)) return@OnSharedPreferenceChangeListener
        renderPremiumCard()
        renderSmartTimerProControls()
        renderTestTimerState()
        scheduleStatusRefreshIfNeeded()
    }

    private val websiteThemeOptions = listOf(
        WebsiteThemeMode.DARK to R.string.theme_dark,
        WebsiteThemeMode.LIGHT to R.string.theme_light,
        WebsiteThemeMode.SYSTEM to R.string.theme_system
    )

    private val recoverySpeedOptions = listOf(
        2 to R.string.recovery_2s,
        3 to R.string.recovery_3s,
        4 to R.string.recovery_4s,
    )

    private val cooldownDurationOptions = listOf(
        5 to R.string.cooldown_5m,
        15 to R.string.cooldown_15m,
        30 to R.string.cooldown_30m,
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        prefs = AppPrefs(this)
        binding.btnBack.setOnClickListener { finish() }

        binding.rowPremium.setOnClickListener {
            openPremiumPage()
        }

        binding.rowWebsiteTheme.setOnClickListener {
            val idx = websiteThemeOptions.indexOfFirst { it.first == prefs.websiteThemeMode }
            val next = websiteThemeOptions[(idx + 1) % websiteThemeOptions.size].first
            prefs.websiteThemeMode = next
            renderPremiumCard()
        renderThemeTile()
        }

        binding.rowOpenInAppPrompts.setOnClickListener {
            prefs.hideOpenInAppPrompts = !prefs.hideOpenInAppPrompts
            renderOpenInAppPromptsTile()
        }

        binding.rowSyncFilters.setOnClickListener {
            FilterSync.syncNow(this)
        }

        binding.rowWebsiteData.setOnClickListener {
            startActivity(Intent(this, WebsiteDataActivity::class.java))
        }

        binding.rowVideoSpeed.setOnClickListener {
            binding.switchVideoSpeed.toggle()
        }

        binding.switchVideoSpeed.setOnCheckedChangeListener { _, isChecked ->
            if (updatingSwitch) return@setOnCheckedChangeListener
            prefs.videoSpeedEnabled = isChecked
            renderVideoSpeedRow()
        }

        binding.chipVideoSpeed.setOnClickListener { anchor ->
            showSpeedStepper(anchor)
        }

        binding.btnToggleActiveRecovery.setOnClickListener {
            if (prefs.isInCooldown()) {
                showCooldownLockedToast()
                return@setOnClickListener
            }
            if (!prefs.isActiveRecoveryUnlocked()) {
                if (prefs.canStartActiveRecoveryPreview()) {
                    prefs.startActiveRecoveryPreview()
                    prefs.setActiveRecoveryEnabled(true)
                    showToast(getString(R.string.premium_preview_started))
                    renderPremiumCard()
                    renderSmartTimerProControls()
                } else {
                    openPremiumPage()
                }
                return@setOnClickListener
            }
            prefs.setActiveRecoveryEnabled(!prefs.isActiveRecoveryEnabled)
            renderSmartTimerProControls()
        }

        binding.btnAllowedChannelsInfo.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.exclude_channels_title)
                .setMessage(buildAllowedChannelsInfoMessage())
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }

        binding.rowAllowedChannels.setOnClickListener {
            if (prefs.isInCooldown()) {
                showCooldownLockedToast()
                return@setOnClickListener
            }
            if (supportFragmentManager.findFragmentByTag("allowed_channels") != null) return@setOnClickListener
            AllowedChannelsSheet.newInstance(0).apply {
                onChanged = {
                    renderPremiumCard()
                    renderSmartTimerProControls()
                }
            }.show(supportFragmentManager, "allowed_channels")
        }

        binding.rowAboutDeSocial.setOnClickListener {
            onAboutTapped()
        }

        binding.btnGitHub.setOnClickListener {
            openExternalUrl(AppLinks.GITHUB_URL)
        }

        binding.btnPrivacyPolicy.setOnClickListener {
            openExternalUrl(AppLinks.PRIVACY_POLICY_URL)
        }

        binding.rowAdPrivacy.setOnClickListener {
            AdConsent.showPrivacyOptionsForm(this)
        }

        binding.rowDeveloperMode.setOnClickListener {
            binding.switchDeveloperMode.toggle()
        }

        binding.switchDeveloperMode.setOnCheckedChangeListener { _, isChecked ->
            if (updatingSwitch) return@setOnCheckedChangeListener
            if (!isChecked) {
                disableDeveloperMode()
            }
        }

        binding.rowTestTimer.setOnClickListener {
            if (prefs.isInCooldown()) {
                showCooldownLockedToast()
                return@setOnClickListener
            }
            binding.switchTestTimer.toggle()
        }

        binding.switchTestTimer.setOnCheckedChangeListener { _, isChecked ->
            if (updatingSwitch) return@setOnCheckedChangeListener
            if (prefs.isInCooldown()) {
                updatingSwitch = true
                binding.switchTestTimer.isChecked = prefs.isTestMode
                updatingSwitch = false
                showCooldownLockedToast()
                return@setOnCheckedChangeListener
            }
            prefs.setTestMode(isChecked)
            renderTestTimerState()
        }

        binding.rowClearSync.setOnClickListener {
            binding.switchClearSync.toggle()
        }

        binding.switchClearSync.setOnCheckedChangeListener { _, isChecked ->
            if (updatingSwitch) return@setOnCheckedChangeListener
            prefs.clearSync = isChecked
            if (isChecked) {
                FilterSync.clearSync(this)
                showToast(getString(R.string.clear_sync_done))
            }
            renderSyncFiltersRow(FilterSync.getState(this))
        }

        binding.rowShowQuickGuide.setOnClickListener {
            binding.switchShowQuickGuide.toggle()
        }

        binding.switchShowQuickGuide.setOnCheckedChangeListener { _, isChecked ->
            if (updatingSwitch) return@setOnCheckedChangeListener
            if (isChecked) {
                prefs.resetQuickGuide()
            } else {
                prefs.dismissQuickGuide()
            }
        }

        renderPremiumCard()
        renderThemeTile()
        renderOpenInAppPromptsTile()
        renderVideoSpeedRow()
        renderSmartTimerProControls()
        renderDeveloperOptions()
        renderAboutSection()
    }

    override fun onStart() {
        super.onStart()
        prefs.registerListener(prefsListener)
        FilterSync.addListener(this, filterSyncListener)
        renderPremiumCard()
        renderSmartTimerProControls()
        renderTestTimerState()
        scheduleStatusRefreshIfNeeded()
    }

    override fun onStop() {
        super.onStop()
        prefs.unregisterListener(prefsListener)
        FilterSync.removeListener(filterSyncListener)
        activeSpeedPopup?.dismiss()
        activeSpeedPopup = null
        stopSyncSpin()
        handler.removeCallbacks(statusRefresh)
    }

    private fun renderSyncFiltersRow(state: FilterSyncState) {
        val disabled = FilterSync.isSyncDisabled(this)
        binding.rowSyncFilters.isEnabled = !disabled
        binding.rowSyncFilters.alpha = if (disabled) 0.5f else 1f

        if (disabled) {
            binding.txtSyncFiltersStatus.setText(R.string.sync_status_disabled)
            stopSyncSpin()
            return
        }

        val isSyncing = state.status == FilterSyncStatus.SYNCING
        if (isSyncing) {
            binding.txtSyncFiltersStatus.setText(R.string.sync_pill_syncing)
            startSyncSpin()
            return
        }

        val timeText = if (state.lastSyncedAtMs > 0L) {
            FilterSync.formatRelativeTime(this, state.lastSyncedAtMs)
        } else {
            null
        }
        binding.txtSyncFiltersStatus.text = when (state.status) {
            FilterSyncStatus.UPDATED -> getString(
                R.string.sync_status_updated,
                timeText ?: getString(R.string.sync_time_just_now),
            )
            FilterSyncStatus.ALREADY_UPDATED -> getString(
                R.string.sync_status_up_to_date,
                timeText ?: getString(R.string.sync_time_just_now),
            )
            FilterSyncStatus.FAILED -> if (timeText != null) {
                getString(R.string.sync_status_failed_with_time, timeText)
            } else {
                getString(R.string.sync_status_failed)
            }
            else -> if (timeText != null) {
                getString(R.string.sync_status_last_updated, timeText)
            } else {
                getString(R.string.sync_status_never)
            }
        }
        stopSyncSpin()
    }

    private fun buildAllowedChannelsInfoMessage(): CharSequence {
        val placeholder = "[icon]"
        val raw = getString(R.string.allowed_channels_info, placeholder)
        val start = raw.indexOf(placeholder)
        val drawable = ContextCompat.getDrawable(this, R.drawable.ic_active_recovery)?.mutate()
        if (start < 0 || drawable == null) return raw

        val iconSize = dpToPx(15f)
        drawable.setBounds(0, 0, iconSize, iconSize)
        drawable.setTint(ContextCompat.getColor(this, R.color.timer_green))
        val align = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ImageSpan.ALIGN_CENTER
        } else {
            ImageSpan.ALIGN_BOTTOM
        }
        return SpannableStringBuilder(raw).apply {
            setSpan(ImageSpan(drawable, align), start, start + placeholder.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun dpToPx(dp: Float): Int = (dp * resources.displayMetrics.density).toInt()

    private fun startSyncSpin() {
        if (syncSpinAnimator?.isRunning == true) return
        syncSpinAnimator = ObjectAnimator.ofFloat(binding.imgSyncFilters, View.ROTATION, 0f, 360f).apply {
            duration = 900L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            start()
        }
    }

    private fun stopSyncSpin() {
        syncSpinAnimator?.cancel()
        syncSpinAnimator = null
        binding.imgSyncFilters.rotation = 0f
    }

    private fun scheduleStatusRefreshIfNeeded() {
        handler.removeCallbacks(statusRefresh)
        if (prefs.isInCooldown() || prefs.isActiveRecoveryPreviewActive()) {
            handler.postDelayed(statusRefresh, 1000L)
        }
    }

    private fun openPremiumPage() {
        startActivity(Intent(this, PremiumActivity::class.java))
    }

    private fun renderPremiumCard() {
        val subscribed = prefs.hasActiveSubscription
        binding.pillPremiumBadge.visibility = if (subscribed) View.VISIBLE else View.GONE
        binding.txtPremiumStatus.setText(
            if (subscribed) R.string.premium_status_active else R.string.premium_status_free,
        )
        binding.txtPremiumCta.setText(
            if (subscribed) R.string.premium_banner_cta_manage else R.string.premium_banner_cta_upgrade,
        )
    }

    private fun renderSmartTimerProControls() {
        val locked = prefs.isInCooldown()
        val isPremium = prefs.isPremiumActive()
        val proBadgeVis = if (isPremium) View.GONE else View.VISIBLE

        binding.smartTimerGroup.alpha = if (locked) 0.5f else 1f
        binding.badgeProRecovery.visibility = proBadgeVis
        binding.badgeProCooldown.visibility = proBadgeVis
        binding.txtAllowedChannelsCount.text = getString(
            R.string.exclude_channels_count,
            prefs.getExcludedChannels().size,
            prefs.maxExcludedChannels,
        )

        val previewActive = prefs.isActiveRecoveryPreviewActive()
        val canPreview = prefs.canStartActiveRecoveryPreview()
        val activeRecoveryEnabled = prefs.isActiveRecoveryEnabled

        when {
            isPremium -> binding.badgeActiveRecovery.visibility = View.GONE
            previewActive -> {
                binding.badgeActiveRecovery.visibility = View.VISIBLE
                binding.txtBadgeActiveRecovery.text = getString(
                    R.string.premium_badge_preview,
                    formatPauseDuration(prefs.activeRecoveryPreviewRemainingSeconds()),
                )
                binding.txtBadgeActiveRecovery.setTextColor(
                    ContextCompat.getColor(this, R.color.timer_green),
                )
            }
            else -> {
                binding.badgeActiveRecovery.visibility = View.VISIBLE
                binding.txtBadgeActiveRecovery.setText(R.string.premium_badge_pro)
                binding.txtBadgeActiveRecovery.setTextColor(
                    ContextCompat.getColor(this, R.color.text_secondary),
                )
            }
        }

        val highlightButton = activeRecoveryEnabled || canPreview
        binding.btnToggleActiveRecovery.setCardBackgroundColor(
            ContextCompat.getColor(
                this,
                if (highlightButton) R.color.accent else R.color.surface_pill,
            ),
        )
        binding.txtToggleActiveRecovery.setTextColor(
            ContextCompat.getColor(
                this,
                if (highlightButton) R.color.on_accent else R.color.text_primary,
            ),
        )
        binding.txtToggleActiveRecovery.setText(
            when {
                activeRecoveryEnabled -> R.string.state_enabled
                isPremium || previewActive -> R.string.active_recovery_enable
                canPreview -> R.string.active_recovery_try_free
                else -> R.string.active_recovery_unlock
            },
        )

        renderSegmentRow(
            container = binding.recoverySpeedContainer,
            options = recoverySpeedOptions,
            selectedValue = prefs.effectiveAutoRecoverySeconds,
        ) { seconds ->
            if (locked || prefs.isInCooldown()) {
                showCooldownLockedToast()
                return@renderSegmentRow
            }
            if (seconds != AppPrefs.DEFAULT_AUTO_RECOVERY_SECONDS && !prefs.isPremiumActive()) {
                openPremiumPage()
                return@renderSegmentRow
            }
            if (prefs.autoRecoverySeconds != seconds) {
                prefs.updateAutoRecoverySeconds(seconds)
                renderSmartTimerProControls()
            }
        }

        renderSegmentRow(
            container = binding.cooldownDurationContainer,
            options = cooldownDurationOptions,
            selectedValue = prefs.effectiveCooldownMinutes,
        ) { minutes ->
            if (locked || prefs.isInCooldown()) {
                showCooldownLockedToast()
                return@renderSegmentRow
            }
            if (minutes != AppPrefs.DEFAULT_COOLDOWN_MINUTES && !prefs.isPremiumActive()) {
                openPremiumPage()
                return@renderSegmentRow
            }
            if (prefs.cooldownMinutes != minutes) {
                prefs.updateCooldownMinutes(minutes)
                renderSmartTimerProControls()
            }
        }
    }

    private fun <T> renderSegmentRow(
        container: ViewGroup,
        options: List<Pair<T, Int>>,
        selectedValue: T,
        onSelect: (T) -> Unit,
    ) {
        val selectedBg = ContextCompat.getColor(this, R.color.accent)
        val unselectedBg = ContextCompat.getColor(this, R.color.surface_pill)
        val selectedText = ContextCompat.getColor(this, R.color.on_accent)
        val unselectedText = ContextCompat.getColor(this, R.color.text_secondary)
        val inflater = LayoutInflater.from(this)

        container.removeAllViews()
        for ((value, labelRes) in options) {
            val segment = ItemSettingSegmentBinding.inflate(inflater, container, false)
            val isSelected = value == selectedValue
            segment.txtSegmentLabel.setText(labelRes)
            segment.root.setCardBackgroundColor(if (isSelected) selectedBg else unselectedBg)
            segment.txtSegmentLabel.setTextColor(if (isSelected) selectedText else unselectedText)
            segment.root.setOnClickListener { onSelect(value) }
            container.addView(segment.root)
        }
    }

    private fun renderThemeTile() {
        val labelRes = websiteThemeOptions.firstOrNull { it.first == prefs.websiteThemeMode }?.second
            ?: R.string.theme_system
        binding.txtThemeValue.setText(labelRes)
    }

    private fun renderOpenInAppPromptsTile() {
        binding.txtOpenInAppPromptsStatus.setText(
            if (prefs.hideOpenInAppPrompts) R.string.state_enabled else R.string.state_disabled,
        )
    }

    private fun renderVideoSpeedRow() {
        val enabled = prefs.videoSpeedEnabled
        updatingSwitch = true
        binding.switchVideoSpeed.isChecked = enabled
        updatingSwitch = false
        binding.txtVideoSpeed.text = AppPrefs.formatVideoSpeed(prefs.videoSpeed)
        binding.chipVideoSpeed.alpha = if (enabled) 1f else 0.55f
    }

    private fun showSpeedStepper(anchor: View) {
        activeSpeedPopup?.dismiss()
        val mediumTypeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val arrowHeight = dpToPx(32f)
        val centerHeight = maxOf(anchor.height, dpToPx(28f))
        val popupWidth = maxOf(anchor.width, dpToPx(64f))
        val popupHeight = arrowHeight * 2 + centerHeight

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        val card = MaterialCardView(this).apply {
            setCardBackgroundColor(ContextCompat.getColor(this@SettingsActivity, R.color.surface_tonal))
            radius = dpToPx(16f).toFloat()
            cardElevation = dpToPx(6f).toFloat()
            strokeWidth = 0
            layoutParams = ViewGroup.LayoutParams(popupWidth, popupHeight)
            addView(content)
        }

        fun createArrowButton(rotationDeg: Float): FrameLayout {
            val icon = ImageView(this).apply {
                setImageResource(R.drawable.ic_chevron_right)
                rotation = rotationDeg
                scaleType = ImageView.ScaleType.FIT_CENTER
                ImageViewCompat.setImageTintList(
                    this,
                    ContextCompat.getColorStateList(this@SettingsActivity, R.color.text_primary),
                )
                layoutParams = FrameLayout.LayoutParams(dpToPx(16f), dpToPx(16f), Gravity.CENTER)
            }
            return FrameLayout(this).apply {
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    arrowHeight,
                )
                addView(icon)
            }
        }

        val btnUp = createArrowButton(-90f)
        val btnDown = createArrowButton(90f)
        val txtValue = TextView(this).apply {
            textSize = 12f
            typeface = mediumTypeface
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                centerHeight,
            )
        }

        val popup = PopupWindow(card, popupWidth, popupHeight, true).apply {
            isOutsideTouchable = true
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            elevation = dpToPx(6f).toFloat()
        }

        var currentSpeed = prefs.videoSpeed

        fun syncStepper() {
            txtValue.text = AppPrefs.formatVideoSpeed(currentSpeed)
            val canIncrease = currentSpeed < AppPrefs.MAX_VIDEO_SPEED - 0.001f
            val canDecrease = currentSpeed > AppPrefs.MIN_VIDEO_SPEED + 0.001f
            btnUp.isEnabled = canIncrease
            btnUp.alpha = if (canIncrease) 1f else 0.3f
            btnDown.isEnabled = canDecrease
            btnDown.alpha = if (canDecrease) 1f else 0.3f
        }

        fun stepBy(delta: Float) {
            val stepped = (((currentSpeed + delta) * 4f).roundToInt() / 4f)
                .coerceIn(AppPrefs.MIN_VIDEO_SPEED, AppPrefs.MAX_VIDEO_SPEED)
            if (stepped == currentSpeed) return
            currentSpeed = stepped
            prefs.videoSpeed = stepped
            renderVideoSpeedRow()
            syncStepper()
        }

        btnUp.setOnClickListener { stepBy(AppPrefs.VIDEO_SPEED_STEP) }
        btnDown.setOnClickListener { stepBy(-AppPrefs.VIDEO_SPEED_STEP) }
        txtValue.setOnClickListener { popup.dismiss() }
        syncStepper()

        content.addView(btnUp)
        content.addView(txtValue)
        content.addView(btnDown)

        card.pivotX = popupWidth / 2f
        card.pivotY = popupHeight / 2f
        card.scaleY = 0.45f
        card.alpha = 0f

        activeSpeedPopup = popup
        popup.setOnDismissListener {
            if (activeSpeedPopup === popup) activeSpeedPopup = null
        }
        popup.showAsDropDown(anchor, 0, -(popupHeight + anchor.height) / 2)
        card.animate()
            .scaleY(1f)
            .alpha(1f)
            .setDuration(140L)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    private fun renderTestTimerState() {
        val locked = prefs.isInCooldown()
        updatingSwitch = true
        binding.switchTestTimer.isChecked = prefs.isTestMode
        binding.switchTestTimer.isEnabled = !locked
        binding.rowTestTimer.alpha = if (locked) 0.5f else 1f
        updatingSwitch = false
    }

    private fun renderAboutSection() {
        val versionName = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0"
        } catch (_: Exception) {
            "1.0"
        }
        binding.txtAboutVersion.text = getString(R.string.about_version, versionName)
        val privacyVis = if (AdConsent.isPrivacyOptionsRequired(this)) View.VISIBLE else View.GONE
        binding.rowAdPrivacy.visibility = privacyVis
        updateOthersCardCorners()
    }

    private fun openExternalUrl(url: String) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) {
            showToast(getString(R.string.link_not_configured))
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, trimmed.toUri()))
        } catch (_: ActivityNotFoundException) {
            showToast(getString(R.string.link_not_configured))
        }
    }

    private fun renderDeveloperOptions() {
        val visible = if (prefs.developerMode) View.VISIBLE else View.GONE
        binding.rowDeveloperMode.visibility = visible
        binding.rowTestTimer.visibility = visible
        binding.rowClearSync.visibility = visible
        binding.rowShowQuickGuide.visibility = visible
        updateOthersCardCorners()

        updatingSwitch = true
        binding.switchDeveloperMode.isChecked = prefs.developerMode
        binding.switchTestTimer.isChecked = prefs.isTestMode
        binding.switchClearSync.isChecked = prefs.clearSync
        binding.switchShowQuickGuide.isChecked = prefs.isQuickGuideActive()
        updatingSwitch = false
    }

    private fun updateOthersCardCorners() {
        val visibleCards = (0 until binding.othersGroup.childCount)
            .mapNotNull { binding.othersGroup.getChildAt(it) as? MaterialCardView }
            .filter { it.visibility == View.VISIBLE }
        val outer = dpToPx(24f).toFloat()
        val inner = dpToPx(6f).toFloat()
        visibleCards.forEachIndexed { index, card ->
            val top = if (index == 0) outer else inner
            val bottom = if (index == visibleCards.lastIndex) outer else inner
            card.shapeAppearanceModel = ShapeAppearanceModel.builder()
                .setTopLeftCorner(CornerFamily.ROUNDED, top)
                .setTopRightCorner(CornerFamily.ROUNDED, top)
                .setBottomLeftCorner(CornerFamily.ROUNDED, bottom)
                .setBottomRightCorner(CornerFamily.ROUNDED, bottom)
                .build()
        }
    }

    private fun disableDeveloperMode() {
        aboutTapCount = 0
        prefs.developerMode = false
        prefs.clearSync = false
        if (prefs.isTestMode && !prefs.isInCooldown()) {
            prefs.setTestMode(false)
        }
        showToast(getString(R.string.dev_mode_disabled))
        renderDeveloperOptions()
        renderTestTimerState()
        renderSyncFiltersRow(FilterSync.getState(this))
    }

    private fun onAboutTapped() {
        if (prefs.developerMode) return
        aboutTapCount++
        val remaining = DEV_MODE_TAP_COUNT - aboutTapCount
        if (remaining <= 0) {
            aboutTapCount = 0
            prefs.developerMode = true
            showToast(getString(R.string.dev_mode_enabled))
            renderDeveloperOptions()
            renderTestTimerState()
        } else if (aboutTapCount >= 4) {
            showToast(getString(R.string.dev_mode_steps, remaining))
        }
    }

    private fun showCooldownLockedToast() {
        showToast(getString(R.string.settings_locked_cooldown))
    }

    private fun showToast(message: String) {
        activeToast?.cancel()
        activeToast = Toast.makeText(this, message, Toast.LENGTH_SHORT).also { it.show() }
    }

    companion object {
        private const val DEV_MODE_TAP_COUNT = 7
    }
}
