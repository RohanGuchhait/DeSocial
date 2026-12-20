package com.opensource.desocial.ui.main

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.shape.ShapeAppearanceModel
import com.opensource.desocial.R
import com.opensource.desocial.data.AppPrefs
import com.opensource.desocial.data.ExcludedChannel
import com.opensource.desocial.databinding.SheetAllowedChannelsBinding
import com.opensource.desocial.ui.settings.PremiumActivity

class AllowedChannelsSheet : BottomSheetDialogFragment() {

    private var _binding: SheetAllowedChannelsBinding? = null
    private val binding get() = _binding!!

    var onChanged: (() -> Unit)? = null

    private lateinit var prefs: AppPrefs
    private var activeToast: Toast? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = SheetAllowedChannelsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        prefs = AppPrefs(requireContext())

        binding.root.minimumHeight = resolvePeekHeight()
        binding.btnAddChannel.setOnClickListener { submitChannel() }
        binding.inputChannel.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submitChannel()
                true
            } else {
                false
            }
        }

        binding.btnNeedMore.setOnClickListener {
            openPremiumPage()
        }

        renderList()
    }

    override fun onStart() {
        super.onStart()
        renderList()
        val targetPeekHeight = resolvePeekHeight()
        (dialog as? BottomSheetDialog)?.behavior?.apply {
            skipCollapsed = false
            peekHeight = targetPeekHeight
            state = BottomSheetBehavior.STATE_COLLAPSED
        }
    }

    private fun resolvePeekHeight(): Int {
        val screenHeight = resources.displayMetrics.heightPixels
        val passed = arguments?.getInt(ARG_PEEK_HEIGHT, 0) ?: 0
        val fallback = (screenHeight * 0.62f).toInt()
        val height = if (passed > 0) passed else fallback
        return height.coerceAtMost((screenHeight * 0.78f).toInt())
    }

    override fun onDestroyView() {
        super.onDestroyView()
        activeToast?.cancel()
        activeToast = null
        _binding = null
    }

    private fun submitChannel() {
        val raw = binding.inputChannel.text?.toString().orEmpty().trim()
        if (raw.isEmpty()) {
            if (!prefs.isPremiumActive() && prefs.getExcludedChannels().size >= prefs.maxExcludedChannels) {
                openPremiumPage()
            }
            return
        }

        val tokens = raw.split(Regex("\\s+"))
        if (tokens.size > 1) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.blocker_multi_title)
                .setMessage(getString(R.string.blocker_multi_message, tokens.size))
                .setNegativeButton(R.string.blocker_keep_as_one) { _, _ -> addChannels(listOf(raw)) }
                .setPositiveButton(R.string.blocker_add_separately) { _, _ -> addChannels(tokens) }
                .show()
        } else {
            addChannels(listOf(raw))
        }
    }

    private fun addChannels(entries: List<String>) {
        val limit = prefs.maxExcludedChannels
        val result = prefs.addExcludedChannels(entries)
        when {
            result.locked -> showToast(getString(R.string.settings_locked_cooldown))
            result.addedCount > 0 -> {
                binding.inputChannel.text?.clear()
                onChanged?.invoke()
                renderList()
                if (result.hitLimit) {
                    if (!prefs.isPremiumActive()) {
                        openPremiumPage()
                    } else {
                        showToast(
                            getString(
                                R.string.exclude_channels_partial_limit,
                                result.addedCount,
                                limit,
                            ),
                        )
                    }
                }
            }
            result.hitLimit -> {
                if (!prefs.isPremiumActive()) {
                    openPremiumPage()
                } else {
                    showToast(getString(R.string.exclude_channels_limit_reached, limit))
                }
            }
            else -> {
                showToast(getString(R.string.exclude_channel_already_exists))
            }
        }
    }

    private fun renderList() {
        val channels = prefs.getExcludedChannels()
        val limit = prefs.maxExcludedChannels
        val atLimit = channels.size >= limit

        binding.txtCount.text = getString(R.string.exclude_channels_count, channels.size, limit)
        binding.btnNeedMore.visibility = if (prefs.isPremiumActive()) View.GONE else View.VISIBLE
        binding.txtEmpty.text = if (limit == 1) {
            getString(R.string.exclude_channels_empty_single)
        } else {
            getString(R.string.exclude_channels_empty, limit)
        }
        binding.btnAddChannel.alpha = if (atLimit && prefs.isPremiumActive()) 0.45f else 1f
        binding.chipGroupChannels.visibility = if (channels.isNotEmpty()) View.VISIBLE else View.GONE
        binding.emptyStateContainer.visibility = if (channels.isEmpty()) View.VISIBLE else View.GONE

        renderChannelChips(channels, limit)
    }

    private fun renderChannelChips(channels: List<ExcludedChannel>, activeLimit: Int) {
        val context = requireContext()
        val density = resources.displayMetrics.density
        val bgColor = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.surface_tonal))
        val textColor = ContextCompat.getColor(context, R.color.text_primary)
        val closeTint = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.text_secondary))
        val mediumTypeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

        val chipShape = ShapeAppearanceModel.builder()
            .setAllCornerSizes(18f * density)
            .build()

        binding.chipGroupChannels.removeAllViews()
        channels.forEachIndexed { index, channel ->
            val chip = Chip(context).apply {
                text = channel.display
                typeface = mediumTypeface
                textSize = 14f
                setTextColor(textColor)
                chipBackgroundColor = bgColor
                chipStrokeWidth = 0f
                shapeAppearanceModel = chipShape
                chipMinHeight = 36f * density
                setEnsureMinTouchTargetSize(false)
                chipStartPadding = 12f * density
                chipEndPadding = 8f * density
                textStartPadding = 2f * density
                textEndPadding = 4f * density
                isCloseIconVisible = true
                closeIcon = ContextCompat.getDrawable(context, R.drawable.ic_close)
                closeIconTint = closeTint
                closeIconSize = 16f * density
                isCheckable = false
                isClickable = false
                alpha = if (index < activeLimit) 1f else 0.45f
                setOnCloseIconClickListener {
                    if (prefs.isInCooldown()) {
                        showToast(getString(R.string.settings_locked_cooldown))
                        return@setOnCloseIconClickListener
                    }
                    prefs.removeExcludedChannel(channel.id)
                    onChanged?.invoke()
                    renderList()
                }
            }
            binding.chipGroupChannels.addView(chip)
        }
    }

    private fun openPremiumPage() {
        startActivity(Intent(requireContext(), PremiumActivity::class.java))
    }

    private fun showToast(message: String) {
        activeToast?.cancel()
        activeToast = Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).also { it.show() }
    }

    companion object {
        private const val ARG_PEEK_HEIGHT = "peek_height"

        fun newInstance(peekHeight: Int): AllowedChannelsSheet {
            return AllowedChannelsSheet().apply {
                arguments = Bundle().apply {
                    putInt(ARG_PEEK_HEIGHT, peekHeight)
                }
            }
        }
    }
}
