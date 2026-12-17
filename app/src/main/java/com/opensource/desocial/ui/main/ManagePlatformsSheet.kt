package com.opensource.desocial.ui.main

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.ShapeAppearanceModel
import com.opensource.desocial.data.AppPrefs
import com.opensource.desocial.data.FaviconCache
import com.opensource.desocial.databinding.ItemSupportedPlatformBinding
import com.opensource.desocial.databinding.SheetManagePlatformsBinding
import com.opensource.desocial.model.Platform
import com.opensource.desocial.model.SupportedPlatforms

class ManagePlatformsSheet : BottomSheetDialogFragment() {

    private var _binding: SheetManagePlatformsBinding? = null
    private val binding get() = _binding!!

    var onChanged: (() -> Unit)? = null

    private lateinit var prefs: AppPrefs
    private lateinit var adapter: SupportedAdapter

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = SheetManagePlatformsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        prefs = AppPrefs(requireContext())

        adapter = SupportedAdapter(
            isEnabled = { it.id in prefs.enabledPlatformIds },
            onToggle = { platform, checked ->
                prefs.setPlatformEnabled(platform.id, checked)
                onChanged?.invoke()
            }
        )

        binding.recyclerSupported.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerSupported.adapter = adapter
        adapter.submitList(SupportedPlatforms.all)

        binding.inputSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s?.toString()?.trim()?.lowercase().orEmpty()
                val filtered = if (query.isEmpty()) {
                    SupportedPlatforms.all
                } else {
                    SupportedPlatforms.all.filter {
                        it.name.lowercase().contains(query) || it.host.lowercase().contains(query)
                    }
                }
                adapter.submitList(filtered)
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private class SupportedAdapter(
        private val isEnabled: (Platform) -> Boolean,
        private val onToggle: (Platform, Boolean) -> Unit
    ) : RecyclerView.Adapter<SupportedAdapter.ViewHolder>() {

        private var items: List<Platform> = emptyList()

        fun submitList(list: List<Platform>) {
            val oldItems = items
            val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
                override fun getOldListSize(): Int = oldItems.size
                override fun getNewListSize(): Int = list.size
                override fun areItemsTheSame(oldPos: Int, newPos: Int): Boolean =
                    oldItems[oldPos].id == list[newPos].id
                override fun areContentsTheSame(oldPos: Int, newPos: Int): Boolean =
                    oldItems[oldPos] == list[newPos] &&
                        (oldPos == 0) == (newPos == 0) &&
                        (oldPos == oldItems.lastIndex) == (newPos == list.lastIndex)
            })
            items = list
            diff.dispatchUpdatesTo(this)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val binding = ItemSupportedPlatformBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false
            )
            return ViewHolder(binding)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            holder.bind(
                platform = items[position],
                isFirst = position == 0,
                isLast = position == items.lastIndex,
            )
        }

        override fun getItemCount(): Int = items.size

        inner class ViewHolder(
            private val binding: ItemSupportedPlatformBinding
        ) : RecyclerView.ViewHolder(binding.root) {

            fun bind(platform: Platform, isFirst: Boolean, isLast: Boolean) {
                val density = binding.root.resources.displayMetrics.density
                val outer = 24f * density
                val inner = 6f * density
                val top = if (isFirst) outer else inner
                val bottom = if (isLast) outer else inner
                binding.rowPlatform.shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setTopLeftCorner(CornerFamily.ROUNDED, top)
                    .setTopRightCorner(CornerFamily.ROUNDED, top)
                    .setBottomLeftCorner(CornerFamily.ROUNDED, bottom)
                    .setBottomRightCorner(CornerFamily.ROUNDED, bottom)
                    .build()

                binding.txtName.text = platform.name
                binding.txtUrl.text = platform.host

                binding.imgLogo.tag = platform.id
                FaviconCache.load(binding.root.context, platform) { bitmap ->
                    if (binding.imgLogo.tag == platform.id) {
                        binding.imgLogo.setImageBitmap(bitmap)
                    }
                }

                binding.switchEnabled.setOnCheckedChangeListener(null)
                binding.switchEnabled.isChecked = isEnabled(platform)
                binding.switchEnabled.setOnCheckedChangeListener { _, checked ->
                    onToggle(platform, checked)
                }

                binding.rowPlatform.setOnClickListener {
                    binding.switchEnabled.toggle()
                }
            }
        }
    }
}
