package com.opensource.desocial.ui.main

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.opensource.desocial.R
import com.opensource.desocial.data.FaviconCache
import com.opensource.desocial.databinding.ItemPlatformCardBinding
import com.opensource.desocial.model.Platform

class PlatformAdapter(
    private val onOpen: (Platform) -> Unit,
    private val onShield: (Platform) -> Unit,
    private val onAddShortcut: (Platform) -> Unit
) : RecyclerView.Adapter<PlatformAdapter.ViewHolder>() {

    private var items: List<Platform> = emptyList()
    private var pinnedIds: Set<String> = emptySet()

    fun submitList(platforms: List<Platform>, pinnedPlatformIds: Set<String>) {
        items = platforms
        pinnedIds = pinnedPlatformIds
        notifyDataSetChanged()
    }

    fun updatePinnedIds(pinnedPlatformIds: Set<String>) {
        if (pinnedIds == pinnedPlatformIds) return
        pinnedIds = pinnedPlatformIds
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemPlatformCardBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class ViewHolder(
        private val binding: ItemPlatformCardBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(platform: Platform) {
            binding.txtName.text = platform.name
            binding.txtUrl.text = platform.host

            binding.imgLogo.tag = platform.id
            FaviconCache.load(binding.root.context, platform) { bitmap ->
                if (binding.imgLogo.tag == platform.id) {
                    binding.imgLogo.setImageBitmap(bitmap)
                }
            }

            val context = binding.root.context
            val isPinned = platform.id in pinnedIds
            binding.imgShortcutIcon.setImageResource(
                if (isPinned) R.drawable.ic_check_circle else R.drawable.ic_add_to_home
            )
            binding.imgShortcutIcon.imageTintList = ColorStateList.valueOf(
                ContextCompat.getColor(
                    context,
                    if (isPinned) R.color.timer_green else R.color.text_primary
                )
            )
            binding.btnShortcut.contentDescription = context.getString(
                if (isPinned) R.string.shortcut_already_added else R.string.add_shortcut
            )

            binding.btnOpen.setOnClickListener { onOpen(platform) }
            binding.btnShield.setOnClickListener { onShield(platform) }
            binding.btnShortcut.setOnClickListener { onAddShortcut(platform) }
        }
    }
}
