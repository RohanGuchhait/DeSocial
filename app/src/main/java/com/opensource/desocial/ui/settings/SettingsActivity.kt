package com.opensource.desocial.ui.settings

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.opensource.desocial.AppLinks
import com.opensource.desocial.R
import com.opensource.desocial.data.AppPrefs
import com.opensource.desocial.data.FilterSync
import com.opensource.desocial.data.FilterSyncState
import com.opensource.desocial.data.FilterSyncStatus
import com.opensource.desocial.data.PauseMode
import com.opensource.desocial.data.WebsiteThemeMode
import com.opensource.desocial.databinding.ActivitySettingsBinding
import com.opensource.desocial.databinding.ItemSettingSegmentBinding
import com.opensource.desocial.util.AdConsent
import com.opensource.desocial.util.formatPauseDuration

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: AppPrefs

    private var updatingSwitch = false
    private var aboutTapCount = 0
    private var activeToast: Toast? = null
    private var syncSpinAnimator: ObjectAnimator? = null
    private val handler = Handler(Looper.getMainLooper())
    private val filterSyncListener: (FilterSyncState) -> Unit = { state ->
        renderSyncFiltersRow(state)
    }
    private val statusRefresh = object : Runnable {
        override fun run() {
            renderSmartTimerSection()
            if (prefs.isInCooldown() || prefs.isTimerPaused()) {
                handler.postDelayed(this, 1000L)
            }
        }
    }
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (!AppPrefs.isTimerStateKey(key)) return@OnSharedPreferenceChangeListener
        renderSmartTimerSection()
        scheduleStatusRefreshIfNeeded()
    }

    private val websiteThemeOptions = listOf(
        WebsiteThemeMode.DARK to R.string.theme_dark,
        WebsiteThemeMode.LIGHT to R.string.theme_light,
        WebsiteThemeMode.SYSTEM to R.string.theme_system
    )

    private val baseTimerOptions = listOf(
        30 * 60 to R.string.timer_30m,
        60 * 60 to R.string.timer_60m,
        120 * 60 to R.string.timer_120m,
        180 * 60 to R.string.timer_180m
    )

    private val pauseOptions = listOf(
        PauseMode.ON to R.string.pause_option_on,
        PauseMode.PAUSE_24H to R.string.pause_option_24h,
        PauseMode.PAUSE_7D to R.string.pause_option_7d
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

        binding.rowExcludeYouTube.setOnClickListener {
            if (prefs.isInCooldown()) {
                showCooldownLockedToast()
                return@setOnClickListener
            }
            binding.switchExcludeYouTube.toggle()
        }

        binding.switchExcludeYouTube.setOnCheckedChangeListener { _, isChecked ->
            if (updatingSwitch) return@setOnCheckedChangeListener
            if (prefs.isInCooldown()) {
                updatingSwitch = true
                binding.switchExcludeYouTube.isChecked = prefs.excludeYouTube
                updatingSwitch = false
                showCooldownLockedToast()
                return@setOnCheckedChangeListener
            }
            prefs.excludeYouTube = isChecked
        }

        binding.rowOpenInAppPrompts.setOnClickListener {
            binding.switchOpenInAppPrompts.toggle()
        }

        binding.switchOpenInAppPrompts.isChecked = prefs.hideOpenInAppPrompts
        binding.switchOpenInAppPrompts.setOnCheckedChangeListener { _, isChecked ->
            prefs.hideOpenInAppPrompts = isChecked
        }

        binding.rowSyncFilters.setOnClickListener {
            FilterSync.syncNow(this)
        }
        binding.btnSyncFilters.setOnClickListener {
            FilterSync.syncNow(this)
        }

        binding.rowWebsiteData.setOnClickListener {
            startActivity(Intent(this, WebsiteDataActivity::class.java))
        }

        binding.rowSimpleView.setOnClickListener {
            binding.switchSimpleView.toggle()
        }

        binding.switchSimpleView.setOnCheckedChangeListener { _, isChecked ->
            if (updatingSwitch) return@setOnCheckedChangeListener
            prefs.simpleView = isChecked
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
            prefs.updateTimerLimitSeconds(
                if (isChecked) AppPrefs.TEST_LIMIT_SECONDS else AppPrefs.DEFAULT_LIMIT_SECONDS,
            )
            renderSmartTimerSection()
        }

        renderSmartTimerSection()
        renderThemeOptions()
        renderDeveloperOptions()
        renderAboutSection()
    }

    override fun onStart() {
        super.onStart()
        prefs.registerListener(prefsListener)
        FilterSync.addListener(this, filterSyncListener)
        renderSmartTimerSection()
        scheduleStatusRefreshIfNeeded()
    }

    override fun onStop() {
        super.onStop()
        prefs.unregisterListener(prefsListener)
        FilterSync.removeListener(filterSyncListener)
        stopSyncSpin()
        handler.removeCallbacks(statusRefresh)
    }

    private fun renderSyncFiltersRow(state: FilterSyncState) {
        val timeText = if (state.lastSyncedAtMs > 0L) {
            FilterSync.formatRelativeTime(this, state.lastSyncedAtMs)
        } else {
            null
        }

        binding.txtSyncFiltersSubtitle.text = when (state.status) {
            FilterSyncStatus.SYNCING -> getString(R.string.sync_status_updating)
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
            FilterSyncStatus.IDLE -> if (timeText != null) {
                getString(R.string.sync_status_last_updated, timeText)
            } else {
                getString(R.string.sync_status_never)
            }
        }

        val isSyncing = state.status == FilterSyncStatus.SYNCING
        val targetVisibility = if (isSyncing) View.VISIBLE else View.GONE
        if (binding.txtSyncPillLabel.visibility != targetVisibility) {
            TransitionManager.beginDelayedTransition(
                binding.rowSyncFilters,
                AutoTransition().apply { duration = 180L },
            )
            binding.txtSyncPillLabel.visibility = targetVisibility
            val padStart = dpToPx(10f)
            val padEnd = dpToPx(if (isSyncing) 12f else 10f)
            binding.syncPillContent.setPadding(padStart, 0, padEnd, 0)
        }

        if (isSyncing) {
            startSyncSpin()
        } else {
            stopSyncSpin()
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
        if (prefs.isInCooldown() || prefs.isTimerPaused()) {
            handler.postDelayed(statusRefresh, 1000L)
        }
    }

    private fun <T> renderSegmentRow(
        container: ViewGroup,
        options: List<Pair<T, Int>>,
        selectedValue: T,
        onSelect: (T) -> Unit,
    ) {
        val selectedBg = ContextCompat.getColor(this, R.color.accent)
        val unselectedBg = ContextCompat.getColor(this, R.color.bg_screen)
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

    private fun renderThemeOptions() {
        renderSegmentRow(
            container = binding.themeContainer,
            options = websiteThemeOptions,
            selectedValue = prefs.websiteThemeMode,
        ) { mode ->
            if (prefs.websiteThemeMode != mode) {
                prefs.websiteThemeMode = mode
                renderThemeOptions()
            }
        }
    }

    private fun renderSmartTimerSection() {
        val locked = prefs.isInCooldown()
        binding.txtCooldownLockNotice.visibility = if (locked) View.VISIBLE else View.GONE
        binding.cardSmartTimer.alpha = if (locked) 0.5f else 1f

        updatingSwitch = true
        binding.switchExcludeYouTube.isChecked = prefs.excludeYouTube
        binding.switchExcludeYouTube.isEnabled = !locked
        binding.switchTestTimer.isChecked = prefs.isTestMode
        binding.switchTestTimer.isEnabled = !locked
        binding.rowTestTimer.alpha = if (locked) 0.5f else 1f
        updatingSwitch = false

        renderTimerOptions(locked)
        renderPauseOptions(locked)
    }

    private fun renderTimerOptions(locked: Boolean) {
        renderSegmentRow(
            container = binding.timerContainer,
            options = baseTimerOptions,
            selectedValue = prefs.timerLimitSeconds,
        ) { seconds ->
            if (locked || prefs.isInCooldown()) {
                showCooldownLockedToast()
                return@renderSegmentRow
            }
            if (prefs.timerLimitSeconds != seconds) {
                prefs.updateTimerLimitSeconds(seconds)
                renderSmartTimerSection()
            }
        }
    }

    private fun renderPauseOptions(locked: Boolean) {
        val activeMode = prefs.activePauseMode()
        binding.txtPauseSubtitle.text = if (activeMode == PauseMode.ON) {
            getString(R.string.pause_timer_subtitle)
        } else {
            val remaining = formatPauseDuration(prefs.pauseRemainingSeconds())
            getString(R.string.pause_timer_active_subtitle, remaining)
        }

        renderSegmentRow(
            container = binding.pauseContainer,
            options = pauseOptions,
            selectedValue = activeMode,
        ) { mode ->
            if (locked || prefs.isInCooldown()) {
                showCooldownLockedToast()
                return@renderSegmentRow
            }
            if (prefs.setPauseMode(mode)) {
                renderSmartTimerSection()
                scheduleStatusRefreshIfNeeded()
            }
        }
    }

    private fun renderAboutSection() {
        val versionName = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0"
        } catch (_: Exception) {
            "1.0"
        }
        binding.txtAboutVersion.text = getString(R.string.about_version, versionName)
        val privacyVis = if (AdConsent.isPrivacyOptionsRequired(this)) View.VISIBLE else View.GONE
        binding.dividerAdPrivacy.visibility = privacyVis
        binding.rowAdPrivacy.visibility = privacyVis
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
        binding.dividerDeveloperMode.visibility = visible
        binding.rowDeveloperMode.visibility = visible
        binding.dividerSimpleView.visibility = visible
        binding.rowSimpleView.visibility = visible
        binding.dividerTestTimer.visibility = visible
        binding.rowTestTimer.visibility = visible

        updatingSwitch = true
        binding.switchDeveloperMode.isChecked = prefs.developerMode
        binding.switchSimpleView.isChecked = prefs.simpleView
        binding.switchTestTimer.isChecked = prefs.isTestMode
        updatingSwitch = false
    }

    private fun disableDeveloperMode() {
        aboutTapCount = 0
        prefs.developerMode = false
        prefs.simpleView = false
        if (prefs.isTestMode && !prefs.isInCooldown()) {
            prefs.updateTimerLimitSeconds(AppPrefs.DEFAULT_LIMIT_SECONDS)
        }
        showToast(getString(R.string.dev_mode_disabled))
        renderDeveloperOptions()
        renderSmartTimerSection()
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
            renderSmartTimerSection()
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
