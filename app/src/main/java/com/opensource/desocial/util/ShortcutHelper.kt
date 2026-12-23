package com.opensource.desocial.util

import android.content.Context
import android.content.IntentSender
import android.graphics.Bitmap
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.opensource.desocial.model.Platform
import com.opensource.desocial.ui.web.WebAppActivity

object ShortcutHelper {

    private const val SHORTCUT_PREFIX = "platform_"
    private const val DYNAMIC_PREFIX = "dynamic_platform_"

    fun pinnedPlatformIds(context: Context): Set<String> {
        return ShortcutManagerCompat.getShortcuts(
            context,
            ShortcutManagerCompat.FLAG_MATCH_PINNED,
        ).mapNotNull { info ->
            info.id.takeIf { it.startsWith(SHORTCUT_PREFIX) }?.removePrefix(SHORTCUT_PREFIX)
        }.toSet()
    }

    fun isPinSupported(context: Context): Boolean {
        return ShortcutManagerCompat.isRequestPinShortcutSupported(context)
    }

    fun syncDynamicShortcuts(context: Context, platforms: List<Platform>) {
        val maxCount = ShortcutManagerCompat.getMaxShortcutCountPerActivity(context)
            .coerceAtLeast(0)
        if (maxCount == 0) return

        val shortcuts = platforms.take(maxCount).map { platform ->
            buildShortcut(
                context = context,
                shortcutId = "$DYNAMIC_PREFIX${platform.id}",
                platform = platform,
                label = platform.name,
                iconBitmap = PlatformIcons.buildShieldShortcutBitmap(context, platform.id),
            )
        }
        ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts)
    }

    fun updatePinnedShortcut(
        context: Context,
        platform: Platform,
        label: String,
        iconBitmap: Bitmap,
    ): Boolean {
        return ShortcutManagerCompat.updateShortcuts(
            context,
            listOf(buildShortcut(context, "$SHORTCUT_PREFIX${platform.id}", platform, label, iconBitmap)),
        )
    }

    fun pinPlatformShortcut(
        context: Context,
        platform: Platform,
        label: String = platform.name,
        iconBitmap: Bitmap = PlatformIcons.buildShieldShortcutBitmap(context, platform.id),
        callback: IntentSender? = null,
    ): Boolean {
        if (!isPinSupported(context)) {
            return false
        }

        val shortcut = buildShortcut(context, "$SHORTCUT_PREFIX${platform.id}", platform, label, iconBitmap)
        return ShortcutManagerCompat.requestPinShortcut(context, shortcut, callback)
    }

    private fun buildShortcut(
        context: Context,
        shortcutId: String,
        platform: Platform,
        label: String,
        iconBitmap: Bitmap,
    ): ShortcutInfoCompat {
        val safeLabel = label.trim().ifEmpty { platform.name }
        return ShortcutInfoCompat.Builder(context, shortcutId)
            .setShortLabel(safeLabel)
            .setLongLabel(safeLabel)
            .setIcon(IconCompat.createWithBitmap(iconBitmap))
            .setIntent(WebAppActivity.createIntent(context, platform.id))
            .build()
    }
}
