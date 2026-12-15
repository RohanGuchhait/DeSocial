package com.opensource.desocial.ui.main

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.card.MaterialCardView
import com.opensource.desocial.R
import com.opensource.desocial.data.AppPrefs
import com.opensource.desocial.data.FaviconCache
import com.opensource.desocial.data.FilterSync
import com.opensource.desocial.databinding.ItemShieldFilterBinding
import com.opensource.desocial.databinding.SheetShieldBinding
import com.opensource.desocial.model.ShieldFilter
import com.opensource.desocial.model.ShieldFilterSection
import com.opensource.desocial.model.ShieldFilters
import com.opensource.desocial.model.SupportedPlatforms
import com.opensource.desocial.ui.shield.ContentBlockerActivity

class ShieldSheet : BottomSheetDialogFragment() {

    private var _binding: SheetShieldBinding? = null
    private val binding get() = _binding!!

    private lateinit var prefs: AppPrefs
    private var activePopup: PopupWindow? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = SheetShieldBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        prefs = AppPrefs(requireContext())

        val platformId = arguments?.getString(ARG_PLATFORM_ID).orEmpty()
        val platform = SupportedPlatforms.findById(platformId)
        val useSimpleView = prefs.developerMode && prefs.simpleView

        if (useSimpleView) {
            binding.txtShieldTitle.setText(R.string.shield_simple_title)
            binding.cardPlatformLogo.visibility = View.VISIBLE
            bindSimpleShieldIcon(platformId)
        } else {
            val platformName = platform?.name ?: getString(R.string.shield)
            binding.txtShieldTitle.text = getString(R.string.shield_title, platformName)
            ImageViewCompat.setImageTintList(binding.imgPlatformLogo, null)

            if (platform != null) {
                binding.cardPlatformLogo.visibility = View.VISIBLE
                FaviconCache.load(requireContext(), platform) { bitmap ->
                    _binding?.imgPlatformLogo?.setImageBitmap(bitmap)
                }
            } else {
                binding.cardPlatformLogo.visibility = View.GONE
            }
        }

        renderSections(ShieldFilters.sectionsFor(platformId))
    }

    private fun bindSimpleShieldIcon(platformId: String) {
        if (platformId == "instagram") {
            ImageViewCompat.setImageTintList(binding.imgPlatformLogo, null)
            binding.imgPlatformLogo.setImageResource(R.drawable.ic_shield_gradient)
            return
        }
        binding.imgPlatformLogo.setImageResource(R.drawable.ic_shield)
        val tintColor = when (platformId) {
            "youtube" -> Color.parseColor("#FF2E3A")
            "reddit" -> Color.parseColor("#FF4500")
            "twitter" -> Color.parseColor("#1D9BF0")
            else -> ContextCompat.getColor(requireContext(), R.color.text_primary)
        }
        ImageViewCompat.setImageTintList(binding.imgPlatformLogo, ColorStateList.valueOf(tintColor))
    }

    private fun renderSections(sections: List<ShieldFilterSection>) {
        val container = binding.sectionsContainer
        container.removeAllViews()
        val inflater = LayoutInflater.from(requireContext())

        sections.forEachIndexed { sectionIndex, section ->
            if (section.titleRes != null) {
                val header = TextView(requireContext()).apply {
                    setText(section.titleRes)
                    textSize = 16f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        topMargin = if (sectionIndex == 0) 0 else dpToPx(22)
                        bottomMargin = dpToPx(10)
                        marginStart = dpToPx(18)
                        marginEnd = dpToPx(18)
                    }
                }
                container.addView(header)
            }

            val card = MaterialCardView(requireContext()).apply {
                setCardBackgroundColor(ContextCompat.getColor(context, R.color.surface_tonal))
                radius = dpToPx(22).toFloat()
                cardElevation = 0f
                strokeWidth = 0
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    if (section.titleRes == null && sectionIndex > 0) {
                        topMargin = dpToPx(16)
                    }
                }
            }

            val listLayout = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            }

            section.filters.forEachIndexed { index, filter ->
                if (index > 0) {
                    val divider = View(requireContext()).apply {
                        setBackgroundColor(ContextCompat.getColor(context, R.color.divider))
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            dpToPx(1),
                        ).apply {
                            marginStart = dpToPx(18)
                            marginEnd = dpToPx(18)
                        }
                    }
                    listLayout.addView(divider)
                }

                val row = ItemShieldFilterBinding.inflate(inflater, listLayout, false)
                bindFilterRow(row, filter)
                listLayout.addView(row.root)
            }

            card.addView(listLayout)
            container.addView(card)
        }
    }

    private fun bindFilterRow(
        row: ItemShieldFilterBinding,
        filter: ShieldFilter,
    ) {
        row.txtFilterTitle.setText(filter.titleRes)

        if (!FilterSync.isFilterAvailable(requireContext(), filter)) {
            row.txtFilterSubtitle.setText(R.string.filter_unavailable)
            row.txtFilterSubtitle.visibility = View.VISIBLE
            row.chipTier.visibility = View.GONE
            row.switchFilter.isChecked = false
            row.switchFilter.isEnabled = false
            row.root.isClickable = false
            row.root.isFocusable = false
            row.root.alpha = 0.5f
            return
        }

        if (filter.subtitleRes != null) {
            row.txtFilterSubtitle.setText(filter.subtitleRes)
            row.txtFilterSubtitle.visibility = View.VISIBLE
        } else {
            row.txtFilterSubtitle.visibility = View.GONE
        }

        val enabled = prefs.isFilterEnabled(filter.id)
        row.switchFilter.isChecked = enabled

        if (filter.hasTierToggle) {
            row.chipTier.visibility = View.VISIBLE
            updateTierChip(row, prefs.isFilterAdvance(filter.id), enabled)
            row.chipTier.setOnClickListener {
                val nextAdvance = !prefs.isFilterAdvance(filter.id)
                prefs.setFilterAdvance(filter.id, nextAdvance)
                updateTierChip(row, nextAdvance, row.switchFilter.isChecked)
            }
        } else if (filter.hasSpeedSelector) {
            row.chipTier.visibility = View.VISIBLE
            updateSpeedChip(row, prefs.getFilterSpeed(filter.id), enabled)
            row.chipTier.setOnClickListener { anchor ->
                showSpeedStepper(anchor, filter, row)
            }
        } else if (filter.hasManageButton) {
            row.chipTier.visibility = View.VISIBLE
            updateManageChip(row, enabled)
            row.chipTier.setOnClickListener {
                startActivity(Intent(requireContext(), ContentBlockerActivity::class.java))
            }
        } else {
            row.chipTier.visibility = View.GONE
        }

        row.switchFilter.setOnCheckedChangeListener { _, isChecked ->
            prefs.setFilterEnabled(filter.id, isChecked)
            if (filter.hasTierToggle) {
                updateTierChip(row, prefs.isFilterAdvance(filter.id), isChecked)
            } else if (filter.hasSpeedSelector) {
                updateSpeedChip(row, prefs.getFilterSpeed(filter.id), isChecked)
            } else if (filter.hasManageButton) {
                updateManageChip(row, isChecked)
            }
        }

        row.root.setOnClickListener {
            row.switchFilter.toggle()
        }
    }

    private fun showSpeedStepper(
        anchor: View,
        filter: ShieldFilter,
        row: ItemShieldFilterBinding,
    ) {
        activePopup?.dismiss()
        val context = requireContext()
        val mediumTypeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val arrowHeight = dpToPx(32)
        val centerHeight = maxOf(anchor.height, dpToPx(28))
        val popupWidth = maxOf(anchor.width, dpToPx(74))
        val popupHeight = arrowHeight * 2 + centerHeight

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        val card = MaterialCardView(context).apply {
            setCardBackgroundColor(ContextCompat.getColor(context, R.color.bg_screen))
            radius = dpToPx(12).toFloat()
            cardElevation = dpToPx(6).toFloat()
            strokeWidth = 0
            layoutParams = ViewGroup.LayoutParams(popupWidth, popupHeight)
            addView(content)
        }

        fun createArrowButton(rotationDeg: Float): FrameLayout {
            val icon = ImageView(context).apply {
                setImageResource(R.drawable.ic_chevron_right)
                rotation = rotationDeg
                scaleType = ImageView.ScaleType.FIT_CENTER
                ImageViewCompat.setImageTintList(
                    this,
                    ContextCompat.getColorStateList(context, R.color.text_primary),
                )
                layoutParams = FrameLayout.LayoutParams(dpToPx(16), dpToPx(16), Gravity.CENTER)
            }
            return FrameLayout(context).apply {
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
        val txtValue = TextView(context).apply {
            textSize = 12f
            typeface = mediumTypeface
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                centerHeight,
            )
        }

        val popup = PopupWindow(card, popupWidth, popupHeight, true).apply {
            isOutsideTouchable = true
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            elevation = dpToPx(6).toFloat()
        }

        var currentSpeed = prefs.getFilterSpeed(filter.id)
            .coerceIn(ShieldFilters.MIN_VIDEO_SPEED, ShieldFilters.MAX_VIDEO_SPEED)

        fun syncStepper() {
            txtValue.text = ShieldFilters.formatSpeed(currentSpeed)
            val canIncrease = currentSpeed < ShieldFilters.MAX_VIDEO_SPEED - 0.001f
            val canDecrease = currentSpeed > ShieldFilters.MIN_VIDEO_SPEED + 0.001f
            btnUp.isEnabled = canIncrease
            btnUp.alpha = if (canIncrease) 1f else 0.3f
            btnDown.isEnabled = canDecrease
            btnDown.alpha = if (canDecrease) 1f else 0.3f
        }

        fun stepBy(delta: Float) {
            val stepped = (Math.round((currentSpeed + delta) * 4f) / 4f)
                .coerceIn(ShieldFilters.MIN_VIDEO_SPEED, ShieldFilters.MAX_VIDEO_SPEED)
            if (stepped == currentSpeed) return
            currentSpeed = stepped
            prefs.setFilterSpeed(filter.id, stepped)
            updateSpeedChip(row, stepped, row.switchFilter.isChecked)
            syncStepper()
        }

        btnUp.setOnClickListener { stepBy(ShieldFilters.VIDEO_SPEED_STEP) }
        btnDown.setOnClickListener { stepBy(-ShieldFilters.VIDEO_SPEED_STEP) }
        txtValue.setOnClickListener { popup.dismiss() }
        syncStepper()

        content.addView(btnUp)
        content.addView(txtValue)
        content.addView(btnDown)

        card.pivotX = popupWidth / 2f
        card.pivotY = popupHeight / 2f
        card.scaleY = 0.45f
        card.alpha = 0f

        activePopup = popup
        popup.setOnDismissListener {
            if (activePopup === popup) activePopup = null
        }
        popup.showAsDropDown(anchor, 0, -(popupHeight + anchor.height) / 2)
        card.animate()
            .scaleY(1f)
            .alpha(1f)
            .setDuration(140L)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    private fun updateTierChip(row: ItemShieldFilterBinding, advance: Boolean, enabled: Boolean) {
        row.txtTier.setText(if (advance) R.string.shield_tier_advance else R.string.shield_tier_basic)
        row.chipTier.alpha = if (enabled) 1f else 0.55f
    }

    private fun updateSpeedChip(row: ItemShieldFilterBinding, speed: Float, enabled: Boolean) {
        row.txtTier.text = ShieldFilters.formatSpeed(speed)
        row.chipTier.alpha = if (enabled) 1f else 0.55f
    }

    private fun updateManageChip(row: ItemShieldFilterBinding, enabled: Boolean) {
        row.txtTier.setText(R.string.shield_manage)
        row.chipTier.alpha = if (enabled) 1f else 0.55f
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

    override fun onDestroyView() {
        super.onDestroyView()
        activePopup?.dismiss()
        activePopup = null
        _binding = null
    }

    companion object {
        private const val ARG_PLATFORM_ID = "platform_id"

        fun newInstance(platformId: String): ShieldSheet {
            return ShieldSheet().apply {
                arguments = Bundle().apply {
                    putString(ARG_PLATFORM_ID, platformId)
                }
            }
        }
    }
}
