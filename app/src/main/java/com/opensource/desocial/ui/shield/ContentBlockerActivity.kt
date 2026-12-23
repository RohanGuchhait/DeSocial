package com.opensource.desocial.ui.shield

import android.content.ActivityNotFoundException
import android.content.SharedPreferences
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.TooltipCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.ShapeAppearanceModel
import com.opensource.desocial.R
import com.opensource.desocial.data.BlockerSection
import com.opensource.desocial.data.ContentBlockerStore
import com.opensource.desocial.databinding.ActivityContentBlockerBinding
import com.opensource.desocial.databinding.ItemBlockedEntryBinding
import com.opensource.desocial.databinding.ItemSettingSegmentBinding
import java.text.DateFormat
import java.util.Date

class ContentBlockerActivity : AppCompatActivity() {

    private enum class Tab(
        val labelRes: Int,
        val sectionRes: Int,
        val hintRes: Int,
        val emptyRes: Int,
        val iconRes: Int,
    ) {
        CHANNELS(
            R.string.blocker_tab_channels,
            R.string.blocker_section_channels,
            R.string.blocker_hint_channel,
            R.string.blocker_empty_channels,
            R.drawable.ic_channel,
        ),
        VIDEOS(
            R.string.blocker_tab_videos,
            R.string.blocker_section_videos,
            R.string.blocker_hint_video,
            R.string.blocker_empty_videos,
            R.drawable.ic_video,
        ),
        TITLES(
            R.string.blocker_tab_titles,
            R.string.blocker_section_titles,
            R.string.blocker_hint_title,
            R.string.blocker_empty_titles,
            R.drawable.ic_title,
        ),
    }

    private val dateFormat = DateFormat.getDateInstance(DateFormat.MEDIUM)

    private lateinit var binding: ActivityContentBlockerBinding
    private lateinit var store: ContentBlockerStore
    private lateinit var adapter: BlockedEntryAdapter
    private var activeTab = Tab.CHANNELS
    private var searchQuery = ""
    private var activeToast: Toast? = null
    private val storeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        runOnUiThread { renderEntries() }
    }

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) exportToUri(uri)
    }

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) importFromUri(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityContentBlockerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            insets
        }

        store = ContentBlockerStore(this)
        adapter = BlockedEntryAdapter(
            dateFormat = dateFormat,
            cornerRadiusPx = dpToPx(24).toFloat(),
            horizontalPaddingPx = dpToPx(18),
            innerVerticalPaddingPx = dpToPx(10),
            edgeVerticalPaddingPx = dpToPx(18),
            onRemove = { item -> removeEntry(item) },
        )
        binding.recyclerEntries.layoutManager = LinearLayoutManager(this)
        binding.recyclerEntries.adapter = adapter

        binding.btnBack.setOnClickListener { finish() }
        binding.btnImport.setOnClickListener { launchImport() }
        binding.btnExport.setOnClickListener { launchExport() }
        TooltipCompat.setTooltipText(binding.btnImport, getString(R.string.blocker_import))
        TooltipCompat.setTooltipText(binding.btnExport, getString(R.string.blocker_export))
        binding.btnClearAll.setOnClickListener { confirmClearActiveTab() }
        binding.btnAdd.setOnClickListener { submitEntry() }
        binding.inputBlockEntry.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString()?.trim().orEmpty()
                renderEntries()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        binding.inputBlockEntry.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submitEntry()
                true
            } else {
                false
            }
        }

        renderTabs()
        renderEntries()
    }

    override fun onStart() {
        super.onStart()
        store.registerListener(storeListener)
        renderEntries()
    }

    override fun onStop() {
        super.onStop()
        store.unregisterListener(storeListener)
    }

    private fun renderTabs() {
        val selectedBg = ContextCompat.getColor(this, R.color.accent)
        val unselectedBg = ContextCompat.getColor(this, R.color.surface_card)
        val selectedText = ContextCompat.getColor(this, R.color.on_accent)
        val unselectedText = ContextCompat.getColor(this, R.color.text_secondary)
        val inflater = LayoutInflater.from(this)
        val outer = dpToPx(20).toFloat()
        val inner = dpToPx(4).toFloat()
        val gap = dpToPx(2)
        val tabHeight = dpToPx(40)
        val tabs = Tab.entries

        binding.tabContainer.removeAllViews()
        tabs.forEachIndexed { index, tab ->
            val segment = ItemSettingSegmentBinding.inflate(inflater, binding.tabContainer, false)
            val isSelected = tab == activeTab
            val isFirst = index == 0
            val isLast = index == tabs.lastIndex
            val leftRadius = if (isFirst) outer else inner
            val rightRadius = if (isLast) outer else inner

            segment.root.layoutParams = (segment.root.layoutParams as ViewGroup.MarginLayoutParams).apply {
                height = tabHeight
                marginStart = if (isFirst) 0 else gap
                marginEnd = 0
            }
            segment.root.shapeAppearanceModel = ShapeAppearanceModel.builder()
                .setTopLeftCorner(CornerFamily.ROUNDED, leftRadius)
                .setBottomLeftCorner(CornerFamily.ROUNDED, leftRadius)
                .setTopRightCorner(CornerFamily.ROUNDED, rightRadius)
                .setBottomRightCorner(CornerFamily.ROUNDED, rightRadius)
                .build()
            segment.txtSegmentLabel.setText(tab.labelRes)
            segment.root.setCardBackgroundColor(if (isSelected) selectedBg else unselectedBg)
            segment.txtSegmentLabel.setTextColor(if (isSelected) selectedText else unselectedText)
            segment.root.setOnClickListener {
                if (activeTab != tab) {
                    activeTab = tab
                    binding.inputBlockEntry.text?.clear()
                    renderTabs()
                    renderEntries()
                }
            }
            binding.tabContainer.addView(segment.root)
        }
        binding.inputBlockEntry.setHint(activeTab.hintRes)
    }

    private fun submitEntry() {
        val raw = binding.inputBlockEntry.text?.toString().orEmpty().trim()
        if (raw.isEmpty()) return

        val tokens = raw.split(Regex("\\s+"))
        when (activeTab) {
            Tab.CHANNELS -> {
                if (tokens.size > 1) {
                    promptMultipleEntries(
                        count = tokens.size,
                        onSeparate = { addChannels(tokens) },
                        onSingle = { addChannels(listOf(raw)) },
                    )
                } else {
                    addChannels(listOf(raw))
                }
            }
            Tab.VIDEOS -> {
                val (validCount, addedCount) = store.addVideos(tokens)
                if (validCount == 0) {
                    showToast(getString(R.string.blocker_invalid_video))
                    return
                }
                if (addedCount == 0) {
                    showToast(getString(R.string.blocker_already_exists))
                    return
                }
                finishSubmit()
            }
            Tab.TITLES -> {
                if (tokens.size > 1) {
                    promptMultipleEntries(
                        count = tokens.size,
                        onSeparate = { addTitles(tokens) },
                        onSingle = { addTitles(listOf(raw)) },
                    )
                } else {
                    addTitles(listOf(raw))
                }
            }
        }
    }

    private fun addChannels(entries: List<String>) {
        if (store.addChannelsFromInput(entries) == 0) {
            showToast(getString(R.string.blocker_already_exists))
            return
        }
        finishSubmit()
    }

    private fun addTitles(entries: List<String>) {
        if (store.addTitleKeywords(entries) == 0) {
            showToast(getString(R.string.blocker_already_exists))
            return
        }
        finishSubmit()
    }

    private fun finishSubmit() {
        binding.inputBlockEntry.text?.clear()
        renderEntries()
    }

    private fun promptMultipleEntries(
        count: Int,
        onSeparate: () -> Unit,
        onSingle: () -> Unit,
    ) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.blocker_multi_title)
            .setMessage(getString(R.string.blocker_multi_message, count))
            .setNegativeButton(R.string.blocker_keep_as_one) { _, _ -> onSingle() }
            .setPositiveButton(R.string.blocker_add_separately) { _, _ -> onSeparate() }
            .show()
    }

    private fun removeEntry(item: BlockedEntryRow) {
        when (activeTab) {
            Tab.CHANNELS -> store.removeChannel(item.id)
            Tab.VIDEOS -> store.removeVideo(item.id)
            Tab.TITLES -> store.removeTitleKeyword(item.id)
        }
        renderEntries()
    }

    private fun renderEntries() {
        val query = searchQuery.lowercase()
        val hasAnyStored: Boolean
        val rows: List<BlockedEntryRow>
        when (activeTab) {
            Tab.CHANNELS -> {
                val all = store.getBlockedChannels()
                hasAnyStored = all.isNotEmpty()
                rows = all
                    .filter { ch ->
                        query.isEmpty() ||
                            ch.display.lowercase().contains(query) ||
                            ch.handle.lowercase().contains(query) ||
                            ch.name.lowercase().contains(query) ||
                            ch.channelId.lowercase().contains(query)
                    }
                    .map { ch -> BlockedEntryRow(id = ch.id, primary = ch.display, addedAt = ch.addedAt) }
            }
            Tab.VIDEOS -> {
                val all = store.getBlockedVideos()
                hasAnyStored = all.isNotEmpty()
                rows = all
                    .filter { v ->
                        query.isEmpty() ||
                            v.videoId.lowercase().contains(query) ||
                            v.title.lowercase().contains(query)
                    }
                    .map { v -> BlockedEntryRow(id = v.videoId, primary = v.videoId, addedAt = v.addedAt) }
            }
            Tab.TITLES -> {
                val all = store.getBlockedTitles()
                hasAnyStored = all.isNotEmpty()
                rows = all
                    .filter { entry -> query.isEmpty() || entry.keyword.lowercase().contains(query) }
                    .map { entry -> BlockedEntryRow(id = entry.keyword, primary = entry.keyword, addedAt = entry.addedAt) }
            }
        }

        val hasItems = rows.isNotEmpty()
        binding.txtSectionLabel.setText(activeTab.sectionRes)
        binding.txtCountBadge.text = rows.size.toString()
        binding.btnClearAll.visibility = if (hasItems && query.isEmpty()) View.VISIBLE else View.GONE
        binding.recyclerEntries.visibility = if (hasItems) View.VISIBLE else View.GONE
        binding.txtEmptyState.visibility = if (hasItems) View.GONE else View.VISIBLE
        binding.txtEmptyState.setText(
            if (hasAnyStored && query.isNotEmpty()) R.string.blocker_no_matches else activeTab.emptyRes,
        )

        adapter.update(rows, activeTab.iconRes)
    }

    private fun confirmClearActiveTab() {
        val tabName = getString(activeTab.labelRes)
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.blocker_clear_confirm_title, tabName))
            .setMessage(getString(R.string.blocker_clear_confirm_message, tabName))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.blocker_clear) { _, _ ->
                when (activeTab) {
                    Tab.CHANNELS -> store.clearChannels()
                    Tab.VIDEOS -> store.clearVideos()
                    Tab.TITLES -> store.clearTitles()
                }
                renderEntries()
            }
            .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            ?.setTextColor(ContextCompat.getColor(this, R.color.timer_red))
    }

    private fun launchExport() {
        if (!store.hasAnyBlockedEntries()) {
            showToast(getString(R.string.blocker_export_empty))
            return
        }
        try {
            exportLauncher.launch(EXPORT_FILE_NAME)
        } catch (_: ActivityNotFoundException) {
            showToast(getString(R.string.no_file_picker))
        }
    }

    private fun launchImport() {
        try {
            importLauncher.launch(arrayOf("text/plain", "text/markdown", "text/*"))
        } catch (_: ActivityNotFoundException) {
            showToast(getString(R.string.no_file_picker))
        }
    }

    private fun exportToUri(uri: Uri) {
        val exported = try {
            contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(store.exportToText().toByteArray(Charsets.UTF_8))
                true
            } ?: false
        } catch (_: Exception) {
            false
        }
        showToast(getString(if (exported) R.string.blocker_export_done else R.string.blocker_export_failed))
    }

    private fun importFromUri(uri: Uri) {
        val text = try {
            contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        } catch (_: Exception) {
            null
        }
        if (text == null) {
            showToast(getString(R.string.blocker_import_failed))
            return
        }

        val fallback = when (activeTab) {
            Tab.CHANNELS -> BlockerSection.CHANNELS
            Tab.VIDEOS -> BlockerSection.VIDEOS
            Tab.TITLES -> BlockerSection.TITLES
        }
        val result = store.importFromText(text, fallback)
        renderEntries()
        val message = if (result.totalAdded > 0) {
            getString(R.string.blocker_import_done, result.totalAdded)
        } else {
            getString(R.string.blocker_import_none)
        }
        showToast(message)
    }

    private fun showToast(message: String) {
        activeToast?.cancel()
        activeToast = Toast.makeText(this, message, Toast.LENGTH_SHORT).also { it.show() }
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

    companion object {
        private const val EXPORT_FILE_NAME = "desocial_blocked_list.txt"
    }

    private data class BlockedEntryRow(
        val id: String,
        val primary: String,
        val addedAt: Long,
    )

    private class BlockedEntryAdapter(
        private val dateFormat: DateFormat,
        private val cornerRadiusPx: Float,
        private val horizontalPaddingPx: Int,
        private val innerVerticalPaddingPx: Int,
        private val edgeVerticalPaddingPx: Int,
        private val onRemove: (BlockedEntryRow) -> Unit,
    ) : RecyclerView.Adapter<BlockedEntryAdapter.Holder>() {

        private var items: List<BlockedEntryRow> = emptyList()
        private var iconRes: Int = R.drawable.ic_channel

        private val shapeSingle = buildShape(cornerRadiusPx, cornerRadiusPx)
        private val shapeTop = buildShape(cornerRadiusPx, 0f)
        private val shapeMiddle = buildShape(0f, 0f)
        private val shapeBottom = buildShape(0f, cornerRadiusPx)

        fun update(newItems: List<BlockedEntryRow>, newIconRes: Int) {
            items = newItems
            iconRes = newIconRes
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val binding = ItemBlockedEntryBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return Holder(binding)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val item = items[position]
            val binding = holder.binding
            binding.imgEntryIcon.setImageResource(iconRes)
            binding.txtEntryPrimary.text = item.primary
            if (item.addedAt > 0L) {
                binding.txtEntrySecondary.text = binding.root.context.getString(
                    R.string.blocker_added_on,
                    dateFormat.format(Date(item.addedAt)),
                )
                binding.txtEntrySecondary.visibility = View.VISIBLE
            } else {
                binding.txtEntrySecondary.visibility = View.GONE
            }
            binding.cardEntry.shapeAppearanceModel = when {
                items.size == 1 -> shapeSingle
                position == 0 -> shapeTop
                position == items.lastIndex -> shapeBottom
                else -> shapeMiddle
            }
            val topPadding = if (position == 0) edgeVerticalPaddingPx else innerVerticalPaddingPx
            val bottomPadding = if (position == items.lastIndex) edgeVerticalPaddingPx else innerVerticalPaddingPx
            binding.rowEntryContent.setPadding(
                horizontalPaddingPx,
                topPadding,
                horizontalPaddingPx,
                bottomPadding,
            )
            binding.btnRemove.setOnClickListener { onRemove(item) }
        }

        override fun getItemCount(): Int = items.size

        private fun buildShape(top: Float, bottom: Float): ShapeAppearanceModel =
            ShapeAppearanceModel.builder()
                .setTopLeftCorner(CornerFamily.ROUNDED, top)
                .setTopRightCorner(CornerFamily.ROUNDED, top)
                .setBottomLeftCorner(CornerFamily.ROUNDED, bottom)
                .setBottomRightCorner(CornerFamily.ROUNDED, bottom)
                .build()

        class Holder(val binding: ItemBlockedEntryBinding) : RecyclerView.ViewHolder(binding.root)
    }
}
