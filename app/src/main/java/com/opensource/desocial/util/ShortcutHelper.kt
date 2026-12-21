package com.opensource.desocial.util

import android.content.Context
import android.content.IntentSender
import android.graphics.Bitmap
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.opensource.desocial.data.AppPrefs
import com.opensource.desocial.data.FaviconCache
import com.opensource.desocial.model.Platform
import com.opensource.desocial.ui.web.WebAppActivity

object ShortcutHelper {

    private const val SHORTCUT_PREFIX = "platform_"

    fun pinnedPlatformIds(context: Context): Set<String> {
        return ShortcutManagerCompat.getShortcuts(
            context,
            ShortcutManagerCompat.FLAG_MATCH_PINNED,
        ).mapNotNull { info ->
            info.id.takeIf { it.startsWith(SHORTCUT_PREFIX) }?.removePrefix(SHORTCUT_PREFIX)
        }.toSet()
    }

    fun updatePinnedShortcuts(context: Context) {
        val pinnedIds = pinnedPlatformIds(context)
        if (pinnedIds.isEmpty()) return

        val prefs = AppPrefs(context)
        val updated = pinnedIds.mapNotNull { id ->
            val platform = prefs.findPlatformById(id) ?: return@mapNotNull null
            val builder = ShortcutInfoCompat.Builder(context, "$SHORTCUT_PREFIX${platform.id}")
                .setShortLabel(platform.name)
                .setLongLabel(platform.name)
                .setIntent(WebAppActivity.createIntent(context, platform.id))
            FaviconCache.getCached(context, platform)?.let {
                builder.setIcon(IconCompat.createWithBitmap(it))
            }
            builder.build()
        }
        if (updated.isNotEmpty()) {
            ShortcutManagerCompat.updateShortcuts(context, updated)
        }
    }

    fun isPinSupported(context: Context): Boolean {
        return ShortcutManagerCompat.isRequestPinShortcutSupported(context)
    }

    fun syncDynamicShortcuts(context: Context, platforms: List<Platform>) {
        val maxCount = ShortcutManagerCompat.getMaxShortcutCountPerActivity(context)
            .coerceAtLeast(0)
        if (maxCount == 0) return

        val shortcuts = platforms.take(maxCount).map { platform ->
            buildShortcut(context, platform, FaviconCache.getOrFallback(context, platform))
        }
        ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts)
    }

    fun updatePinnedShortcutIfPresent(context: Context, platform: Platform, iconBitmap: Bitmap) {
        val shortcutId = "$SHORTCUT_PREFIX${platform.id}"
        val hasPinned = platform.id in pinnedPlatformIds(context)
        val hasDynamic = ShortcutManagerCompat.getDynamicShortcuts(context)
            .any { it.id == shortcutId }
        if (!hasPinned && !hasDynamic) return
        ShortcutManagerCompat.updateShortcuts(context, listOf(buildShortcut(context, platform, iconBitmap)))
    }

    fun pinPlatformShortcut(
        context: Context,
        platform: Platform,
        callback: IntentSender? = null,
    ): Boolean {
        if (!isPinSupported(context)) {
            return false
        }

        val iconBitmap = FaviconCache.getOrFallback(context, platform)
        val shortcut = buildShortcut(context, platform, iconBitmap)
        return ShortcutManagerCompat.requestPinShortcut(context, shortcut, callback)
    }

    private fun buildShortcut(
        context: Context,
        platform: Platform,
        iconBitmap: Bitmap,
    ): ShortcutInfoCompat {
        return ShortcutInfoCompat.Builder(context, "$SHORTCUT_PREFIX${platform.id}")
            .setShortLabel(platform.name)
            .setLongLabel(platform.name)
            .setIcon(IconCompat.createWithBitmap(iconBitmap))
            .setIntent(WebAppActivity.createIntent(context, platform.id))
            .build()
    }
}
