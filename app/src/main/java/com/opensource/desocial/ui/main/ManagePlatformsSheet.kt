package com.opensource.desocial.ui.main

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.ShapeAppearanceModel
import com.opensource.desocial.R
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

        adapter = SheetAdapter(
            onActionClick = { platform ->
                togglePlatform(platform)
            },
            onHeaderInfoClick = { title, messageRes ->
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle(title)
                    .setMessage(messageRes)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            },
        )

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

    override fun onStart() {
        super.onStart()
        val fixedHeight = resolveSheetHeight()
        dialog?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        val sheetDialog = dialog as? BottomSheetDialog ?: return
        val bottomSheet = sheetDialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
        bottomSheet?.layoutParams = bottomSheet?.layoutParams?.apply {
            height = fixedHeight
        }
        sheetDialog.behavior.apply {
            peekHeight = fixedHeight
            maxHeight = fixedHeight
            skipCollapsed = true
            state = BottomSheetBehavior.STATE_EXPANDED
        }
    }

    private fun resolveSheetHeight(): Int {
        return (resources.displayMetrics.heightPixels * 0.76f).toInt()
    }

    private fun togglePlatform(platform: Platform) {
        val currentlyAdded = platform.id in prefs.enabledPlatformIds
        if (SupportedPlatforms.isShieldSupported(platform.id)) {
            prefs.setPlatformEnabled(platform.id, !currentlyAdded)
        } else if (currentlyAdded) {
            prefs.removeCustomPlatform(platform.id)
        } else {
            prefs.addCustomPlatform(platform)
        }
        refreshList()
        onChanged?.invoke()
    }

    private fun refreshList() {
        adapter.submitList(buildRows(currentQuery))
    }

    private fun buildRows(rawQuery: String): List<SheetRow> {
        val query = rawQuery.trim()
        val lower = query.lowercase()
        val enabledIds = prefs.enabledPlatformIds
        val addedCustom = prefs.getCustomPlatforms().filter { it.id in enabledIds }

        val rows = mutableListOf<SheetRow>()
        if (query.isEmpty()) {
            addSection(
                rows = rows,
                headerId = "header_shield",
                title = getString(R.string.section_shield_supported),
                platforms = SupportedPlatforms.all,
                enabledIds = enabledIds,
            )
            if (addedCustom.isNotEmpty()) {
                addSection(
                    rows = rows,
                    headerId = "header_added",
                    title = getString(R.string.section_added_websites),
                    platforms = addedCustom,
                    enabledIds = enabledIds,
                )
            }
            val addedHosts = addedCustom.map { it.host.lowercase() }.toSet()
            val remainingRecommended = SupportedPlatforms.recommended.filterNot {
                it.host.lowercase() in addedHosts
            }
            if (remainingRecommended.isNotEmpty()) {
                addSection(
                    rows = rows,
                    headerId = "header_recommended",
                    title = getString(R.string.section_recommended),
                    platforms = remainingRecommended,
                    enabledIds = enabledIds,
                    infoMessageRes = R.string.recommended_shield_info,
                )
            }
            return rows
        }

        val normalizedHost = SupportedPlatforms.normalizeHost(query)
        val shieldHostMatch = normalizedHost?.let { SupportedPlatforms.findShieldByHost(it) }

        val websiteMatches = mutableListOf<Platform>()
        val seenHosts = HashSet<String>()

        if (normalizedHost != null && shieldHostMatch == null) {
            val existing = addedCustom.firstOrNull { it.host.equals(normalizedHost, ignoreCase = true) }
                ?: SupportedPlatforms.recommended.firstOrNull { it.host.equals(normalizedHost, ignoreCase = true) }
                ?: SupportedPlatforms.createCustomPlatform(normalizedHost)
            if (existing != null && seenHosts.add(existing.host.lowercase())) {
                websiteMatches.add(existing)
            }
        }

        for (item in addedCustom) {
            if (matchesQuery(item, lower) && seenHosts.add(item.host.lowercase())) {
                websiteMatches.add(item)
            }
        }

        for (item in SupportedPlatforms.recommended) {
            if (matchesQuery(item, lower) && seenHosts.add(item.host.lowercase())) {
                websiteMatches.add(item)
            }
        }

        val shieldMatches = SupportedPlatforms.all.filter {
            matchesQuery(it, lower) || it.id == shieldHostMatch?.id
        }

        if (websiteMatches.isNotEmpty()) {
            addSection(
                rows = rows,
                headerId = "header_recommended",
                title = getString(R.string.section_recommended),
                platforms = websiteMatches,
                enabledIds = enabledIds,
                infoMessageRes = R.string.recommended_shield_info,
            )
        }

        if (shieldMatches.isNotEmpty()) {
            addSection(
                rows = rows,
                headerId = "header_shield",
                title = getString(R.string.section_shield_supported),
                platforms = shieldMatches,
                enabledIds = enabledIds,
            )
        }

        if (rows.isEmpty()) {
            rows.add(SheetRow.EmptyHint(getString(R.string.search_domain_empty_hint)))
        }
        return rows
    }

    private fun matchesQuery(platform: Platform, lowerQuery: String): Boolean {
        return platform.name.lowercase().contains(lowerQuery) ||
            platform.host.lowercase().contains(lowerQuery)
    }

    private fun addSection(
        rows: MutableList<SheetRow>,
        headerId: String,
        title: String,
        platforms: List<Platform>,
        enabledIds: Set<String>,
        infoMessageRes: Int? = null,
    ) {
        if (platforms.isEmpty()) return
        rows.add(
            SheetRow.Header(
                id = headerId,
                title = title,
                isFirstSection = rows.isEmpty(),
                infoMessageRes = infoMessageRes,
            ),
        )
        platforms.forEachIndexed { index, platform ->
            rows.add(
                SheetRow.PlatformItem(
                    platform = platform,
                    isAdded = platform.id in enabledIds,
                    isFirst = index == 0,
                    isLast = index == platforms.lastIndex,
                ),
            )
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private sealed class SheetRow {
        data class Header(
            val id: String,
            val title: String,
            val isFirstSection: Boolean,
            val infoMessageRes: Int? = null,
        ) : SheetRow()

        data class PlatformItem(
            val platform: Platform,
            val isAdded: Boolean,
            val isFirst: Boolean,
            val isLast: Boolean,
        ) : SheetRow()

        data class EmptyHint(val message: String) : SheetRow()
    }

    private class SheetAdapter(
        private val onActionClick: (Platform) -> Unit,
        private val onHeaderInfoClick: (String, Int) -> Unit,
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        private var items: List<SheetRow> = emptyList()

        fun submitList(list: List<SheetRow>) {
            val oldItems = items
            val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
                override fun getOldListSize(): Int = oldItems.size
                override fun getNewListSize(): Int = list.size

                override fun areItemsTheSame(oldPos: Int, newPos: Int): Boolean {
                    val old = oldItems[oldPos]
                    val new = list[newPos]
                    return when {
                        old is SheetRow.Header && new is SheetRow.Header -> old.id == new.id
                        old is SheetRow.PlatformItem && new is SheetRow.PlatformItem ->
                            old.platform.id == new.platform.id
                        old is SheetRow.EmptyHint && new is SheetRow.EmptyHint -> true
                        else -> false
                    }
                }

                override fun areContentsTheSame(oldPos: Int, newPos: Int): Boolean {
                    return oldItems[oldPos] == list[newPos]
                }
            })
            items = list
            diff.dispatchUpdatesTo(this)
        }

        override fun getItemViewType(position: Int): Int = when (items[position]) {
            is SheetRow.Header -> VIEW_TYPE_HEADER
            is SheetRow.PlatformItem -> VIEW_TYPE_PLATFORM
            is SheetRow.EmptyHint -> VIEW_TYPE_EMPTY
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val context = parent.context
            return when (viewType) {
                VIEW_TYPE_HEADER -> {
                    val density = context.resources.displayMetrics.density
                    val container = LinearLayout(context).apply {
                        layoutParams = RecyclerView.LayoutParams(
                            RecyclerView.LayoutParams.MATCH_PARENT,
                            RecyclerView.LayoutParams.WRAP_CONTENT,
                        )
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    val tv = TextView(context).apply {
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                        )
                        textSize = 13f
                        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                        setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                    }
                    val infoSize = (26 * density).toInt()
                    val infoPad = (5 * density).toInt()
                    val infoBtn = ImageView(context).apply {
                        layoutParams = LinearLayout.LayoutParams(infoSize, infoSize).apply {
                            marginStart = (2 * density).toInt()
                        }
                        setPadding(infoPad, infoPad, infoPad, infoPad)
                        setImageResource(R.drawable.ic_info_exclamation)
                        ImageViewCompat.setImageTintList(
                            this,
                            ColorStateList.valueOf(ContextCompat.getColor(context, R.color.text_secondary)),
                        )
                        isClickable = true
                        isFocusable = true
                    }
                    container.addView(tv)
                    container.addView(infoBtn)
                    HeaderViewHolder(container, tv, infoBtn, onHeaderInfoClick)
                }
                VIEW_TYPE_EMPTY -> {
                    val density = context.resources.displayMetrics.density
                    val tv = TextView(context).apply {
                        layoutParams = RecyclerView.LayoutParams(
                            RecyclerView.LayoutParams.MATCH_PARENT,
                            RecyclerView.LayoutParams.WRAP_CONTENT,
                        )
                        gravity = Gravity.CENTER
                        textSize = 13f
                        setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                        val padH = (16 * density).toInt()
                        val padV = (32 * density).toInt()
                        setPadding(padH, padV, padH, padV)
                    }
                    EmptyViewHolder(tv)
                }
                else -> {
                    val binding = ItemSupportedPlatformBinding.inflate(
                        LayoutInflater.from(context),
                        parent,
                        false,
                    )
                    PlatformViewHolder(binding)
                }
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val row = items[position]) {
                is SheetRow.Header -> (holder as HeaderViewHolder).bind(row)
                is SheetRow.PlatformItem -> (holder as PlatformViewHolder).bind(row)
                is SheetRow.EmptyHint -> (holder as EmptyViewHolder).bind(row)
            }
        }

        override fun getItemCount(): Int = items.size

        private class HeaderViewHolder(
            private val container: LinearLayout,
            private val textView: TextView,
            private val infoButton: ImageView,
            private val onInfoClick: (String, Int) -> Unit,
        ) : RecyclerView.ViewHolder(container) {
            fun bind(row: SheetRow.Header) {
                val density = container.resources.displayMetrics.density
                val topPad = if (row.isFirstSection) (2 * density).toInt() else (14 * density).toInt()
                val bottomPad = (8 * density).toInt()
                val sidePad = (4 * density).toInt()
                container.setPadding(sidePad, topPad, sidePad, bottomPad)
                textView.text = row.title
                val messageRes = row.infoMessageRes
                if (messageRes != null) {
                    infoButton.visibility = View.VISIBLE
                    infoButton.contentDescription = row.title
                    infoButton.setOnClickListener { onInfoClick(row.title, messageRes) }
                } else {
                    infoButton.visibility = View.GONE
                    infoButton.setOnClickListener(null)
                }
            }
        }

        private class EmptyViewHolder(private val textView: TextView) : RecyclerView.ViewHolder(textView) {
            fun bind(row: SheetRow.EmptyHint) {
                textView.text = row.message
            }
        }

        inner class PlatformViewHolder(
            private val binding: ItemSupportedPlatformBinding,
        ) : RecyclerView.ViewHolder(binding.root) {

            fun bind(row: SheetRow.PlatformItem) {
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

                binding.imgLogo.tag = platform.id
                FaviconCache.load(context, platform) { bitmap ->
                    if (binding.imgLogo.tag == platform.id) {
                        binding.imgLogo.setImageBitmap(bitmap)
                    }
                }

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

        companion object {
            private const val VIEW_TYPE_HEADER = 0
            private const val VIEW_TYPE_PLATFORM = 1
            private const val VIEW_TYPE_EMPTY = 2
        }
    }
}
