package com.opensource.desocial.ui.main

import android.content.Context
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.ShapeAppearanceModel
import com.opensource.desocial.R
import com.opensource.desocial.data.AppPrefs
import com.opensource.desocial.databinding.ItemSupportedPlatformBinding
import com.opensource.desocial.databinding.SheetManagePlatformsBinding
import com.opensource.desocial.model.Platform
import com.opensource.desocial.model.SupportedPlatforms
import com.opensource.desocial.util.PlatformIcons

class ManagePlatformsSheet : BottomSheetDialogFragment() {

    private var _binding: SheetManagePlatformsBinding? = null
    private val binding get() = _binding!!

    var onChanged: (() -> Unit)? = null

    private lateinit var prefs: AppPrefs
    private lateinit var adapter: SheetAdapter
    private var currentQuery: String = ""

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = SheetManagePlatformsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        prefs = AppPrefs(requireContext())

        adapter = SheetAdapter { platform ->
            togglePlatform(platform)
        }

        binding.recyclerSupported.layoutManager = LinearLayoutManager(requireContext())
        (binding.recyclerSupported.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
        binding.recyclerSupported.adapter = adapter

        binding.btnClearSearch.setOnClickListener {
            binding.inputSearch.text?.clear()
        }

        binding.inputSearch.setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                val imm = requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.hideSoftInputFromWindow(v.windowToken, 0)
                true
            } else {
                false
            }
        }

        binding.inputSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                currentQuery = s?.toString().orEmpty()
                binding.btnClearSearch.visibility = if (currentQuery.isNotEmpty()) View.VISIBLE else View.GONE
                refreshList()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        refreshList()
    }

    private fun togglePlatform(platform: Platform) {
        val currentlyAdded = platform.id in prefs.enabledPlatformIds
        prefs.setPlatformEnabled(platform.id, !currentlyAdded)
        refreshList()
        onChanged?.invoke()
    }

    private fun refreshList() {
        val enabledIds = prefs.enabledPlatformIds
        val query = currentQuery.trim().lowercase()
        val filtered = if (query.isEmpty()) {
            SupportedPlatforms.all
        } else {
            SupportedPlatforms.all.filter {
                it.name.lowercase().contains(query) || it.host.lowercase().contains(query)
            }
        }
        val items = filtered.mapIndexed { index, platform ->
            PlatformRow(
                platform = platform,
                isAdded = platform.id in enabledIds,
                isFirst = index == 0,
                isLast = index == filtered.lastIndex,
            )
        }
        adapter.submitList(items)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private data class PlatformRow(
        val platform: Platform,
        val isAdded: Boolean,
        val isFirst: Boolean,
        val isLast: Boolean,
    )

    private class SheetAdapter(
        private val onActionClick: (Platform) -> Unit,
    ) : RecyclerView.Adapter<SheetAdapter.PlatformViewHolder>() {

        private var items: List<PlatformRow> = emptyList()

        fun submitList(list: List<PlatformRow>) {
            val oldItems = items
            val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
                override fun getOldListSize(): Int = oldItems.size
                override fun getNewListSize(): Int = list.size

                override fun areItemsTheSame(oldPos: Int, newPos: Int): Boolean =
                    oldItems[oldPos].platform.id == list[newPos].platform.id

                override fun areContentsTheSame(oldPos: Int, newPos: Int): Boolean =
                    oldItems[oldPos] == list[newPos]
            })
            items = list
            diff.dispatchUpdatesTo(this)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PlatformViewHolder {
            val binding = ItemSupportedPlatformBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false,
            )
            return PlatformViewHolder(binding)
        }

        override fun onBindViewHolder(holder: PlatformViewHolder, position: Int) {
            holder.bind(items[position])
        }

        override fun getItemCount(): Int = items.size

        inner class PlatformViewHolder(
            private val binding: ItemSupportedPlatformBinding,
        ) : RecyclerView.ViewHolder(binding.root) {

            fun bind(row: PlatformRow) {
                val context = binding.root.context
                val density = context.resources.displayMetrics.density
                val outer = 24f * density
                val inner = 6f * density
                val top = if (row.isFirst) outer else inner
                val bottom = if (row.isLast) outer else inner
                binding.rowPlatform.shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setTopLeftCorner(CornerFamily.ROUNDED, top)
                    .setTopRightCorner(CornerFamily.ROUNDED, top)
                    .setBottomLeftCorner(CornerFamily.ROUNDED, bottom)
                    .setBottomRightCorner(CornerFamily.ROUNDED, bottom)
                    .build()

                val platform = row.platform
                binding.txtName.text = platform.name
                binding.txtUrl.text = platform.host
                PlatformIcons.bindCategoryIcon(binding.imgLogo, platform.id)

                if (row.isAdded) {
                    binding.btnAction.setCardBackgroundColor(ContextCompat.getColor(context, R.color.surface_pill))
                    binding.txtAction.setText(R.string.action_remove)
                    binding.txtAction.setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                } else {
                    binding.btnAction.setCardBackgroundColor(ContextCompat.getColor(context, R.color.accent))
                    binding.txtAction.setText(R.string.action_add)
                    binding.txtAction.setTextColor(ContextCompat.getColor(context, R.color.on_accent))
                }

                val clickListener = View.OnClickListener { onActionClick(platform) }
                binding.btnAction.setOnClickListener(clickListener)
                binding.rowPlatform.setOnClickListener(clickListener)
            }
        }
    }
}
