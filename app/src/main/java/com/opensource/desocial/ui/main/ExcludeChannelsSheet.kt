package com.opensource.desocial.ui.main

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.ShapeAppearanceModel
import com.opensource.desocial.R
import com.opensource.desocial.data.AppPrefs
import com.opensource.desocial.data.ExcludedChannel
import com.opensource.desocial.databinding.ItemExcludedChannelBinding
import com.opensource.desocial.databinding.SheetExcludeChannelsBinding

class ExcludeChannelsSheet : BottomSheetDialogFragment() {

    private var _binding: SheetExcludeChannelsBinding? = null
    private val binding get() = _binding!!

    var onChanged: (() -> Unit)? = null

    private lateinit var prefs: AppPrefs
    private lateinit var adapter: ChannelAdapter
    private var activeToast: Toast? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = SheetExcludeChannelsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        prefs = AppPrefs(requireContext())

        adapter = ChannelAdapter(
            onRemove = { channel ->
                if (prefs.isInCooldown()) {
                    showToast(getString(R.string.settings_locked_cooldown))
                    return@ChannelAdapter
                }
                prefs.removeExcludedChannel(channel.id)
                onChanged?.invoke()
                renderList()
            },
        )

        binding.recyclerChannels.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerChannels.adapter = adapter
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

        renderList()
    }

    override fun onStart() {
        super.onStart()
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
        return height.coerceAtMost((screenHeight * 0.75f).toInt())
    }

    override fun onDestroyView() {
        super.onDestroyView()
        activeToast?.cancel()
        activeToast = null
        _binding = null
    }

    private fun submitChannel() {
        val raw = binding.inputChannel.text?.toString().orEmpty().trim()
        if (raw.isEmpty()) return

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
        val result = prefs.addExcludedChannels(entries)
        when {
            result.locked -> showToast(getString(R.string.settings_locked_cooldown))
            result.addedCount > 0 -> {
                binding.inputChannel.text?.clear()
                onChanged?.invoke()
                renderList()
                if (result.hitLimit) {
                    showToast(
                        getString(
                            R.string.exclude_channels_partial_limit,
                            result.addedCount,
                            AppPrefs.MAX_EXCLUDED_CHANNELS,
                        ),
                    )
                }
            }
            result.hitLimit -> {
                showToast(getString(R.string.exclude_channels_limit_reached, AppPrefs.MAX_EXCLUDED_CHANNELS))
            }
            else -> {
                showToast(getString(R.string.exclude_channel_already_exists))
            }
        }
    }

    private fun renderList() {
        val channels = prefs.getExcludedChannels()
        val atLimit = channels.size >= AppPrefs.MAX_EXCLUDED_CHANNELS
        binding.txtCount.text = getString(
            R.string.exclude_channels_count,
            channels.size,
            AppPrefs.MAX_EXCLUDED_CHANNELS,
        )
        binding.btnAddChannel.alpha = if (atLimit) 0.45f else 1f
        binding.recyclerChannels.visibility = if (channels.isNotEmpty()) View.VISIBLE else View.GONE
        binding.txtEmpty.visibility = if (channels.isEmpty()) View.VISIBLE else View.GONE
        adapter.submitList(channels)
    }

    private fun showToast(message: String) {
        activeToast?.cancel()
        activeToast = Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).also { it.show() }
    }

    private class ChannelAdapter(
        private val onRemove: (ExcludedChannel) -> Unit,
    ) : RecyclerView.Adapter<ChannelAdapter.ViewHolder>() {

        private var items: List<ExcludedChannel> = emptyList()

        fun submitList(list: List<ExcludedChannel>) {
            items = list
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val binding = ItemExcludedChannelBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false,
            )
            return ViewHolder(binding)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            holder.bind(
                channel = items[position],
                isFirst = position == 0,
                isLast = position == items.lastIndex,
            )
        }

        override fun getItemCount(): Int = items.size

        inner class ViewHolder(
            private val binding: ItemExcludedChannelBinding,
        ) : RecyclerView.ViewHolder(binding.root) {

            fun bind(channel: ExcludedChannel, isFirst: Boolean, isLast: Boolean) {
                val density = binding.root.resources.displayMetrics.density
                val outer = 24f * density
                val inner = 6f * density
                val top = if (isFirst) outer else inner
                val bottom = if (isLast) outer else inner
                binding.rowChannel.shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setTopLeftCorner(CornerFamily.ROUNDED, top)
                    .setTopRightCorner(CornerFamily.ROUNDED, top)
                    .setBottomLeftCorner(CornerFamily.ROUNDED, bottom)
                    .setBottomRightCorner(CornerFamily.ROUNDED, bottom)
                    .build()

                binding.txtChannelName.text = channel.display
                binding.btnRemove.setOnClickListener { onRemove(channel) }
            }
        }
    }

    companion object {
        private const val ARG_PEEK_HEIGHT = "peek_height"

        fun newInstance(peekHeight: Int): ExcludeChannelsSheet {
            return ExcludeChannelsSheet().apply {
                arguments = Bundle().apply {
                    putInt(ARG_PEEK_HEIGHT, peekHeight)
                }
            }
        }
    }
}
