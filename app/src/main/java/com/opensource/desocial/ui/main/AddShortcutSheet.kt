package com.opensource.desocial.ui.main

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.card.MaterialCardView
import com.opensource.desocial.R
import com.opensource.desocial.databinding.SheetAddShortcutBinding
import com.opensource.desocial.model.Platform
import com.opensource.desocial.model.SupportedPlatforms
import com.opensource.desocial.util.PlatformIcons
import com.opensource.desocial.util.ShortcutIconStyle

class AddShortcutSheet : BottomSheetDialogFragment() {

    private var _binding: SheetAddShortcutBinding? = null
    private val binding get() = _binding!!

    var onConfirm: ((Platform, String, Bitmap) -> Unit)? = null

    private var customBitmap: Bitmap? = null
    private var selectedStyle = ShortcutIconStyle.CATEGORY
    private lateinit var platform: Platform

    private val pickMedia = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null || _binding == null) return@registerForActivityResult
        val decoded = decodeSquareIcon(uri) ?: return@registerForActivityResult
        customBitmap = decoded
        renderIconPreview()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = SheetAddShortcutBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val platformId = arguments?.getString(ARG_PLATFORM_ID).orEmpty()
        val resolved = SupportedPlatforms.findById(platformId)
        if (resolved == null) {
            dismissAllowingStateLoss()
            return
        }
        platform = resolved

        val alreadyPinned = arguments?.getBoolean(ARG_ALREADY_PINNED, false) == true
        binding.inputShortcutName.setText(platform.name)
        binding.inputShortcutName.setSelection(platform.name.length)
        binding.txtConfirmShortcut.setText(
            if (alreadyPinned) R.string.shortcut_update_button else R.string.add_shortcut,
        )

        val openPicker = View.OnClickListener {
            pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        binding.cardCustomPreview.setOnClickListener(openPicker)
        binding.btnChangeIcon.setOnClickListener(openPicker)

        binding.btnPresetShield.setOnClickListener { selectPreset(ShortcutIconStyle.SHIELD) }
        binding.btnPresetCategory.setOnClickListener { selectPreset(ShortcutIconStyle.CATEGORY) }
        binding.btnPresetLetter.setOnClickListener { selectPreset(ShortcutIconStyle.LETTER) }

        binding.btnResetIcon.setOnClickListener {
            customBitmap = null
            renderIconPreview()
        }

        binding.btnConfirmShortcut.setOnClickListener {
            val label = binding.inputShortcutName.text?.toString()?.trim().orEmpty()
                .ifEmpty { platform.name }
            val iconBitmap = customBitmap ?: PlatformIcons.buildShortcutBitmap(
                context = requireContext(),
                platform = platform,
                style = selectedStyle,
            )
            onConfirm?.invoke(platform, label, iconBitmap)
            dismiss()
        }

        renderPresetThumbnails()
        renderIconPreview()
    }

    private fun selectPreset(style: ShortcutIconStyle) {
        customBitmap = null
        selectedStyle = style
        renderIconPreview()
    }

    private fun renderPresetThumbnails() {
        val context = requireContext()
        binding.imgPresetShield.setImageBitmap(
            PlatformIcons.buildForegroundBitmap(context, platform, ShortcutIconStyle.SHIELD),
        )
        binding.imgPresetCategory.setImageBitmap(
            PlatformIcons.buildForegroundBitmap(context, platform, ShortcutIconStyle.CATEGORY),
        )
        binding.imgPresetLetter.setImageBitmap(
            PlatformIcons.buildForegroundBitmap(context, platform, ShortcutIconStyle.LETTER),
        )
    }

    private fun renderIconPreview() {
        val bitmap = customBitmap
        if (bitmap != null) {
            binding.imgCustomPreview.setImageBitmap(bitmap)
            binding.cardCustomPreview.visibility = View.VISIBLE
            binding.presetRow.visibility = View.GONE
            binding.btnResetIcon.visibility = View.VISIBLE
        } else {
            binding.cardCustomPreview.visibility = View.GONE
            binding.presetRow.visibility = View.VISIBLE
            binding.btnResetIcon.visibility = View.GONE
        }

        val isPresetActive = bitmap == null
        applyPresetCard(binding.btnPresetShield, isPresetActive && selectedStyle == ShortcutIconStyle.SHIELD)
        applyPresetCard(binding.btnPresetCategory, isPresetActive && selectedStyle == ShortcutIconStyle.CATEGORY)
        applyPresetCard(binding.btnPresetLetter, isPresetActive && selectedStyle == ShortcutIconStyle.LETTER)
    }

    private fun applyPresetCard(card: MaterialCardView, selected: Boolean) {
        val bg = if (selected) ContextCompat.getColor(requireContext(), R.color.bg_screen) else Color.TRANSPARENT
        card.setCardBackgroundColor(bg)
        card.alpha = if (selected) 1f else 0.55f
        card.isClickable = !selected
    }

    private fun decodeSquareIcon(uri: Uri): Bitmap? {
        val resolver = requireContext().contentResolver
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val srcW = bounds.outWidth
            val srcH = bounds.outHeight
            if (srcW <= 0 || srcH <= 0) return null

            var sampleSize = 1
            while ((srcW / (sampleSize * 2)) >= ICON_SIZE_PX && (srcH / (sampleSize * 2)) >= ICON_SIZE_PX) {
                sampleSize *= 2
            }

            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                ?: return null

            val side = minOf(decoded.width, decoded.height)
            val x = (decoded.width - side) / 2
            val y = (decoded.height - side) / 2
            val cropped = Bitmap.createBitmap(decoded, x, y, side, side)
            if (cropped !== decoded) decoded.recycle()

            val scaled = if (cropped.width != ICON_SIZE_PX) {
                Bitmap.createScaledBitmap(cropped, ICON_SIZE_PX, ICON_SIZE_PX, true).also {
                    if (it !== cropped) cropped.recycle()
                }
            } else {
                cropped
            }

            val rounded = Bitmap.createBitmap(ICON_SIZE_PX, ICON_SIZE_PX, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(rounded)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            }
            val radius = ICON_SIZE_PX * 0.22f
            canvas.drawRoundRect(
                RectF(0f, 0f, ICON_SIZE_PX.toFloat(), ICON_SIZE_PX.toFloat()),
                radius,
                radius,
                paint,
            )
            scaled.recycle()
            rounded
        } catch (_: Exception) {
            null
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val ARG_PLATFORM_ID = "platform_id"
        private const val ARG_ALREADY_PINNED = "already_pinned"
        private const val ICON_SIZE_PX = 192

        fun newInstance(platformId: String, alreadyPinned: Boolean): AddShortcutSheet {
            return AddShortcutSheet().apply {
                arguments = Bundle().apply {
                    putString(ARG_PLATFORM_ID, platformId)
                    putBoolean(ARG_ALREADY_PINNED, alreadyPinned)
                }
            }
        }
    }
}
