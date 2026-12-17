package com.opensource.desocial.ui.main

import android.content.SharedPreferences
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toDrawable
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.card.MaterialCardView
import com.opensource.desocial.R
import com.opensource.desocial.data.AppPrefs
import com.opensource.desocial.data.PauseMode
import com.opensource.desocial.databinding.ItemSettingSegmentBinding
import com.opensource.desocial.databinding.SheetSmartTimerBinding
import com.opensource.desocial.util.formatPauseDuration

class SmartTimerSheet : BottomSheetDialogFragment() {

    private var _binding: SheetSmartTimerBinding? = null
    private val binding get() = _binding!!

    private lateinit var prefs: AppPrefs
    private var updatingSwitch = false
    private var activeToast: Toast? = null
    private var activeInfoPopup: PopupWindow? = null

    private val handler = Handler(Looper.getMainLooper())
    private val statusRefresh = object : Runnable {
        override fun run() {
            if (_binding == null) return
            prefs.syncCooldown()
            prefs.syncPause()
            renderControls()
            if (prefs.isInCooldown() || prefs.isTimerPaused()) {
                handler.postDelayed(this, 1000L)
            }
        }
    }

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (!AppPrefs.isTimerStateKey(key) || _binding == null) return@OnSharedPreferenceChangeListener
        renderControls()
        scheduleStatusRefreshIfNeeded()
    }

    private val baseTimerOptions = listOf(
        30 * 60 to R.string.timer_30m,
        60 * 60 to R.string.timer_60m,
        120 * 60 to R.string.timer_120m,
        180 * 60 to R.string.timer_180m,
    )

    private val pauseOptions = listOf(
        PauseMode.ON to R.string.pause_option_on,
        PauseMode.PAUSE_24H to R.string.pause_option_24h,
        PauseMode.PAUSE_7D to R.string.pause_option_7d,
    )

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = SheetSmartTimerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        prefs = AppPrefs(requireContext())

        binding.btnExcludeYouTubeInfo.setOnClickListener { anchor ->
            showExcludeYouTubeInfo(anchor)
        }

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

        renderControls()
    }

    override fun onStart() {
        super.onStart()
        prefs.registerListener(prefsListener)
        renderControls()
        scheduleStatusRefreshIfNeeded()
    }

    override fun onStop() {
        super.onStop()
        prefs.unregisterListener(prefsListener)
        handler.removeCallbacks(statusRefresh)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        handler.removeCallbacks(statusRefresh)
        activeToast?.cancel()
        activeToast = null
        activeInfoPopup?.dismiss()
        activeInfoPopup = null
        _binding = null
    }

    private fun renderControls() {
        val locked = prefs.isInCooldown()
        binding.txtTimerBadge.text = when {
            locked -> getString(R.string.timer_in_cooldown)
            prefs.isTimerPaused() -> getString(R.string.timer_paused)
            else -> {
                val seconds = prefs.timerLimitSeconds
                val label = if (seconds < 60) "${seconds}s" else "${seconds / 60}m"
                getString(R.string.smart_timer_limit_badge, label)
            }
        }

        binding.txtCooldownLockNotice.visibility = if (locked) View.VISIBLE else View.GONE
        binding.cardSmartTimerControls.alpha = if (locked) 0.5f else 1f

        updatingSwitch = true
        binding.switchExcludeYouTube.isChecked = prefs.excludeYouTube
        binding.switchExcludeYouTube.isEnabled = !locked
        updatingSwitch = false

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
                renderControls()
            }
        }

        val activeMode = prefs.activePauseMode()
        binding.txtPauseStatus.text = if (activeMode == PauseMode.ON) {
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
                renderControls()
                scheduleStatusRefreshIfNeeded()
            }
        }
    }

    private fun <T> renderSegmentRow(
        container: ViewGroup,
        options: List<Pair<T, Int>>,
        selectedValue: T,
        onSelect: (T) -> Unit,
    ) {
        val context = requireContext()
        val selectedBg = ContextCompat.getColor(context, R.color.accent)
        val unselectedBg = ContextCompat.getColor(context, R.color.bg_sheet)
        val selectedText = ContextCompat.getColor(context, R.color.on_accent)
        val unselectedText = ContextCompat.getColor(context, R.color.text_secondary)
        val inflater = LayoutInflater.from(context)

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

    private fun scheduleStatusRefreshIfNeeded() {
        handler.removeCallbacks(statusRefresh)
        if (prefs.isInCooldown() || prefs.isTimerPaused()) {
            handler.postDelayed(statusRefresh, 1000L)
        }
    }

    private fun showExcludeYouTubeInfo(anchor: View) {
        activeInfoPopup?.dismiss()
        val context = requireContext()
        val padH = dpToPx(14)
        val padV = dpToPx(10)
        val maxWidth = dpToPx(240)

        val textView = TextView(context).apply {
            text = getString(R.string.exclude_youtube_info)
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            textSize = 12f
            setLineSpacing(dpToPx(2).toFloat(), 1f)
            setPadding(padH, padV, padH, padV)
            this.maxWidth = maxWidth
        }

        val card = MaterialCardView(context).apply {
            setCardBackgroundColor(ContextCompat.getColor(context, R.color.bg_screen))
            radius = dpToPx(14).toFloat()
            cardElevation = 0f
            strokeWidth = 0
            addView(textView)
        }

        val widthSpec = View.MeasureSpec.makeMeasureSpec(maxWidth, View.MeasureSpec.AT_MOST)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        card.measure(widthSpec, heightSpec)

        val popup = PopupWindow(card, card.measuredWidth, card.measuredHeight, true).apply {
            isOutsideTouchable = true
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            elevation = dpToPx(6).toFloat()
            setOnDismissListener { activeInfoPopup = null }
        }
        card.setOnClickListener { popup.dismiss() }
        activeInfoPopup = popup

        // Show just above the info icon so it doesn't cover the Pause controls below.
        val xOff = -dpToPx(16)
        val yOff = -(anchor.height + card.measuredHeight + dpToPx(6))
        popup.showAsDropDown(anchor, xOff, yOff)
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

    private fun showCooldownLockedToast() {
        activeToast?.cancel()
        activeToast = Toast.makeText(
            requireContext(),
            R.string.settings_locked_cooldown,
            Toast.LENGTH_SHORT,
        ).also { it.show() }
    }
}
