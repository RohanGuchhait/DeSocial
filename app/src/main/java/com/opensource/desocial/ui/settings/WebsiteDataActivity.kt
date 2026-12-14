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
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.opensource.desocial.R
import com.opensource.desocial.data.AppPrefs
import com.opensource.desocial.data.FaviconCache
import com.opensource.desocial.data.WebDataCleaner
import com.opensource.desocial.databinding.ActivityWebsiteDataBinding
import com.opensource.desocial.databinding.ItemPlatformDataBinding
import com.opensource.desocial.model.Platform
import com.opensource.desocial.model.SupportedPlatforms

class WebsiteDataActivity : AppCompatActivity() {

    private lateinit var binding: ActivityWebsiteDataBinding
    private lateinit var prefs: AppPrefs
    private var otherHosts: List<String> = emptyList()
    private var currentQuery: String = ""
    private var isSearchVisible = false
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
        binding.btnSearch.setOnClickListener { toggleSearch() }
        binding.btnDeleteAll.setOnClickListener { confirmClearAllData() }

        binding.inputSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                currentQuery = s?.toString()?.trim().orEmpty()
                renderWebsites()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        reloadOtherWebsites()
    }

    private fun reloadOtherWebsites() {
        WebDataCleaner.loadOtherWebsiteHosts(prefs) { hosts ->
            if (!isDestroyed) {
                otherHosts = hosts
                renderWebsites()
            }
        }
    }

    private fun toggleSearch() {
        isSearchVisible = !isSearchVisible
        if (isSearchVisible) {
            binding.searchBarCard.visibility = View.VISIBLE
            binding.imgSearchIcon.setImageResource(R.drawable.ic_close)
            binding.inputSearch.requestFocus()
            WindowInsetsControllerCompat(window, binding.inputSearch)
                .show(WindowInsetsCompat.Type.ime())
        } else {
            binding.inputSearch.text?.clear()
            binding.searchBarCard.visibility = View.GONE
            binding.imgSearchIcon.setImageResource(R.drawable.ic_search)
            WindowInsetsControllerCompat(window, binding.inputSearch)
                .hide(WindowInsetsCompat.Type.ime())
        }
    }

    private fun renderWebsites() {
        val normalized = currentQuery.lowercase()
        val platforms = if (normalized.isEmpty()) {
            SupportedPlatforms.all
        } else {
            SupportedPlatforms.all.filter {
                it.name.lowercase().contains(normalized) || it.host.lowercase().contains(normalized)
            }
        }
        val filteredOthers = if (normalized.isEmpty()) {
            otherHosts
        } else {
            otherHosts.filter { it.lowercase().contains(normalized) }
        }

        val inflater = LayoutInflater.from(this)

        binding.platformDataContainer.removeAllViews()
        val hasSocial = platforms.isNotEmpty()
        binding.txtSocialMediaHeader.visibility = if (hasSocial) View.VISIBLE else View.GONE
        binding.cardWebsitesList.visibility = if (hasSocial) View.VISIBLE else View.GONE
        for (platform in platforms) {
            val row = ItemPlatformDataBinding.inflate(inflater, binding.platformDataContainer, false)
            row.txtName.text = platform.name
            row.txtUrl.text = platform.host
            row.imgLogo.tag = platform.id
            FaviconCache.load(this, platform) { bitmap ->
                if (row.imgLogo.tag == platform.id) {
                    row.imgLogo.setImageBitmap(bitmap)
                }
            }
            row.root.setOnClickListener { confirmClearPlatformData(platform) }
            binding.platformDataContainer.addView(row.root)
        }

        binding.otherWebsitesContainer.removeAllViews()
        val hasOthers = filteredOthers.isNotEmpty()
        val showOtherSection = hasOthers || normalized.isEmpty()
        binding.txtOtherWebsitesHeader.visibility = if (showOtherSection) View.VISIBLE else View.GONE
        binding.cardOtherWebsites.visibility = if (hasOthers) View.VISIBLE else View.GONE
        binding.txtNoOtherWebsites.visibility =
            if (!hasOthers && normalized.isEmpty()) View.VISIBLE else View.GONE

        for (host in filteredOthers) {
            val row = ItemPlatformDataBinding.inflate(inflater, binding.otherWebsitesContainer, false)
            val sitePlatform = Platform(
                id = "host_${host.replace('.', '_')}",
                name = host.substringBefore('.').replaceFirstChar { it.uppercaseChar() },
                host = host,
                url = "https://$host",
            )
            row.txtName.text = sitePlatform.name
            row.txtUrl.text = host
            row.imgLogo.tag = sitePlatform.id
            FaviconCache.load(this, sitePlatform) { bitmap ->
                if (row.imgLogo.tag == sitePlatform.id) {
                    row.imgLogo.setImageBitmap(bitmap)
                }
            }
            row.root.setOnClickListener { confirmClearOtherHost(host) }
            binding.otherWebsitesContainer.addView(row.root)
        }

        binding.txtEmptySearch.visibility =
            if (normalized.isNotEmpty() && !hasSocial && !hasOthers) View.VISIBLE else View.GONE
    }

    private fun confirmClearPlatformData(platform: Platform) {
        showDeleteDialog(
            title = getString(R.string.clear_platform_data_title, platform.name),
            message = getString(R.string.clear_platform_data_message, platform.name),
        ) {
            WebDataCleaner.clearPlatformData(platform) {
                if (!isDestroyed) {
                    showToast(getString(R.string.clear_platform_data_done, platform.name))
                }
            }
        }
    }

    private fun confirmClearOtherHost(host: String) {
        showDeleteDialog(
            title = getString(R.string.clear_platform_data_title, host),
            message = getString(R.string.clear_platform_data_message, host),
        ) {
            WebDataCleaner.clearHostData(host, prefs) {
                if (!isDestroyed) {
                    showToast(getString(R.string.clear_platform_data_done, host))
                    reloadOtherWebsites()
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
                    reloadOtherWebsites()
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
