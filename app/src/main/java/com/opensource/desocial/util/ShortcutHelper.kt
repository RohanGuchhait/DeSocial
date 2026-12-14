package com.opensource.desocial.util

import android.content.Context
import android.content.IntentSender
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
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

    fun pinPlatformShortcut(
        context: Context,
        platform: Platform,
        callback: IntentSender? = null,
    ): Boolean {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
            return false
        }

        val iconBitmap = FaviconCache.getOrFallback(context, platform)
        val launchIntent = WebAppActivity.createIntent(context, platform.id, separateWindow = true)

        val shortcut = ShortcutInfoCompat.Builder(context, "$SHORTCUT_PREFIX${platform.id}")
            .setShortLabel(platform.name)
            .setLongLabel(platform.name)
            .setIcon(IconCompat.createWithBitmap(iconBitmap))
            .setIntent(launchIntent)
            .build()

        return ShortcutManagerCompat.requestPinShortcut(context, shortcut, callback)
    }
}
