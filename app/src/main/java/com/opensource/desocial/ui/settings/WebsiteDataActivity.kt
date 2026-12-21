package com.opensource.desocial.ui.settings

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.opensource.desocial.R
import com.opensource.desocial.data.AppPrefs
import com.opensource.desocial.data.FaviconCache
import com.opensource.desocial.data.WebDataCleaner
import com.opensource.desocial.data.WebsiteDataItem
import com.opensource.desocial.databinding.ActivityWebsiteDataBinding
import com.opensource.desocial.databinding.ItemPlatformDataBinding
import com.opensource.desocial.model.Platform

class WebsiteDataActivity : AppCompatActivity() {

    private lateinit var binding: ActivityWebsiteDataBinding
    private lateinit var prefs: AppPrefs
    private var websiteItems: List<WebsiteDataItem> = emptyList()
    private var currentQuery: String = ""
    private var activeToast: Toast? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityWebsiteDataBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        prefs = AppPrefs(this)
        binding.btnBack.setOnClickListener { finish() }
        binding.btnDeleteAll.setOnClickListener { confirmClearAllData() }

        binding.inputSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                currentQuery = s?.toString()?.trim().orEmpty()
                renderWebsites()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        reloadWebsites()
    }

    private fun reloadWebsites() {
        WebDataCleaner.loadWebsitesWithData(prefs) { items ->
            if (!isDestroyed) {
                websiteItems = items
                renderWebsites()
            }
        }
    }

    private fun renderWebsites() {
        val normalized = currentQuery.lowercase()
        val filtered = if (normalized.isEmpty()) {
            websiteItems
        } else {
            websiteItems.filter {
                it.platform.name.lowercase().contains(normalized) ||
                    it.platform.host.lowercase().contains(normalized)
            }
        }

        val inflater = LayoutInflater.from(this)
        binding.platformDataContainer.removeAllViews()
        val hasItems = filtered.isNotEmpty()
        binding.cardWebsitesList.visibility = if (hasItems) View.VISIBLE else View.GONE
        binding.txtEmptySearch.visibility = if (!hasItems) View.VISIBLE else View.GONE
        if (!hasItems) {
            binding.txtEmptySearch.setText(
                if (normalized.isEmpty()) R.string.no_website_data else R.string.no_websites_found,
            )
        }

        for (entry in filtered) {
            val platform = entry.platform
            val row = ItemPlatformDataBinding.inflate(inflater, binding.platformDataContainer, false)
            row.txtName.text = platform.name
            row.txtUrl.text = platform.host
            row.imgLogo.tag = platform.id
            FaviconCache.load(this, platform) { bitmap ->
                if (row.imgLogo.tag == platform.id) {
                    row.imgLogo.setImageBitmap(bitmap)
                }
            }
            row.root.setOnClickListener {
                if (entry.isBuiltIn) {
                    confirmClearPlatformData(platform)
                } else {
                    confirmClearOtherHost(platform.host)
                }
            }
            binding.platformDataContainer.addView(row.root)
        }
    }

    private fun confirmClearPlatformData(platform: Platform) {
        showDeleteDialog(
            title = getString(R.string.clear_platform_data_title, platform.name),
            message = getString(R.string.clear_platform_data_message),
        ) {
            WebDataCleaner.clearPlatformData(platform, prefs) {
                if (!isDestroyed) {
                    showToast(getString(R.string.clear_platform_data_done, platform.name))
                    reloadWebsites()
                }
            }
        }
    }

    private fun confirmClearOtherHost(host: String) {
        showDeleteDialog(
            title = getString(R.string.clear_platform_data_title, host),
            message = getString(R.string.clear_platform_data_message),
        ) {
            WebDataCleaner.clearHostData(host, prefs) {
                if (!isDestroyed) {
                    showToast(getString(R.string.clear_platform_data_done, host))
                    reloadWebsites()
                }
            }
        }
    }

    private fun confirmClearAllData() {
        showDeleteDialog(
            title = getString(R.string.clear_all_data_confirm_title),
            message = getString(R.string.clear_all_data_confirm_message),
        ) {
            WebDataCleaner.clearAllWebsiteData(this) {
                if (!isDestroyed) {
                    showToast(getString(R.string.clear_all_data_done))
                    reloadWebsites()
                }
            }
        }
    }

    private fun showDeleteDialog(title: String, message: String, onConfirm: () -> Unit) {
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setMessage(message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ -> onConfirm() }
            .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            ?.setTextColor(ContextCompat.getColor(this, R.color.timer_red))
    }

    private fun showToast(message: String) {
        activeToast?.cancel()
        activeToast = Toast.makeText(this, message, Toast.LENGTH_SHORT).also { it.show() }
    }
}
