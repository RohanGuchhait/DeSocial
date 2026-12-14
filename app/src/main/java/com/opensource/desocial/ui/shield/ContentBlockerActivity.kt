package com.opensource.desocial.ui.shield

import android.content.SharedPreferences
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.opensource.desocial.R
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
    private var activeTab = Tab.CHANNELS
    private var activeToast: Toast? = null
    private val storeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        runOnUiThread { renderEntries() }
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
        binding.btnBack.setOnClickListener { finish() }
        binding.btnClearAll.setOnClickListener { confirmClearActiveTab() }
        binding.btnAdd.setOnClickListener { submitEntry() }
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
        val unselectedBg = ContextCompat.getColor(this, R.color.bg_screen)
        val selectedText = ContextCompat.getColor(this, R.color.on_accent)
        val unselectedText = ContextCompat.getColor(this, R.color.text_secondary)
        val inflater = LayoutInflater.from(this)

        binding.tabContainer.removeAllViews()
        for (tab in Tab.entries) {
            val segment = ItemSettingSegmentBinding.inflate(inflater, binding.tabContainer, false)
            val isSelected = tab == activeTab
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

        when (activeTab) {
            Tab.CHANNELS -> {
                if (store.addChannelFromInput(raw) == null) {
                    showToast(getString(R.string.blocker_already_exists))
                    return
                }
            }
            Tab.VIDEOS -> {
                if (ContentBlockerStore.extractVideoId(raw) == null) {
                    showToast(getString(R.string.blocker_invalid_video))
                    return
                }
                if (!store.addVideo(raw)) {
                    showToast(getString(R.string.blocker_already_exists))
                    return
                }
            }
            Tab.TITLES -> {
                if (!store.addTitleKeyword(raw)) {
                    showToast(getString(R.string.blocker_already_exists))
                    return
                }
            }
        }

        binding.inputBlockEntry.text?.clear()
        renderEntries()
    }

    private fun renderEntries() {
        val container = binding.entriesContainer
        container.removeAllViews()
        val inflater = LayoutInflater.from(this)

        val rows: List<Triple<String, Long, () -> Unit>> = when (activeTab) {
            Tab.CHANNELS -> store.getBlockedChannels().map { ch ->
                Triple(ch.display, ch.addedAt) {
                    store.removeChannel(ch.id)
                    renderEntries()
                }
            }
            Tab.VIDEOS -> store.getBlockedVideos().map { v ->
                Triple(v.videoId, v.addedAt) {
                    store.removeVideo(v.videoId)
                    renderEntries()
                }
            }
            Tab.TITLES -> store.getBlockedTitles().map { entry ->
                Triple(entry.keyword, entry.addedAt) {
                    store.removeTitleKeyword(entry.keyword)
                    renderEntries()
                }
            }
        }

        val hasItems = rows.isNotEmpty()
        binding.txtSectionLabel.setText(activeTab.sectionRes)
        binding.txtCountBadge.text = rows.size.toString()
        binding.btnClearAll.visibility = if (hasItems) View.VISIBLE else View.GONE
        binding.cardEntries.visibility = if (hasItems) View.VISIBLE else View.GONE
        binding.txtEmptyState.visibility = if (hasItems) View.GONE else View.VISIBLE
        binding.txtEmptyState.setText(activeTab.emptyRes)

        rows.forEachIndexed { index, (primary, addedAt, onRemove) ->
            if (index > 0) {
                val divider = View(this).apply {
                    setBackgroundColor(ContextCompat.getColor(context, R.color.divider))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dpToPx(1),
                    ).apply {
                        marginStart = dpToPx(18)
                        marginEnd = dpToPx(18)
                    }
                }
                container.addView(divider)
            }

            val row = ItemBlockedEntryBinding.inflate(inflater, container, false)
            row.imgEntryIcon.setImageResource(activeTab.iconRes)
            row.txtEntryPrimary.text = primary
            if (addedAt > 0L) {
                row.txtEntrySecondary.text = getString(R.string.blocker_added_on, dateFormat.format(Date(addedAt)))
                row.txtEntrySecondary.visibility = View.VISIBLE
            } else {
                row.txtEntrySecondary.visibility = View.GONE
            }
            row.btnRemove.setOnClickListener { onRemove() }
            container.addView(row.root)
        }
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

    private fun showToast(message: String) {
        activeToast?.cancel()
        activeToast = Toast.makeText(this, message, Toast.LENGTH_SHORT).also { it.show() }
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()
}
