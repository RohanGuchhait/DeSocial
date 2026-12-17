package com.opensource.desocial.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.opensource.desocial.R
import com.opensource.desocial.model.Platform
import com.opensource.desocial.util.ShortcutHelper
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

object FaviconCache {

    private val memoryCache = ConcurrentHashMap<String, Bitmap>()
    private val pendingCallbacks = HashMap<String, MutableList<(Bitmap) -> Unit>>()
    private val executor = Executors.newFixedThreadPool(3)
    private val mainHandler = Handler(Looper.getMainLooper())

    fun getCached(context: Context, platform: Platform): Bitmap? {
        memoryCache[platform.id]?.let { return it }
        val file = iconFile(context, platform.id)
        if (!file.exists()) return null
        val decoded = BitmapFactory.decodeFile(file.absolutePath) ?: return null
        val bitmap = roundCorners(decoded)
        memoryCache[platform.id] = bitmap
        return bitmap
    }

    fun load(context: Context, platform: Platform, onReady: (Bitmap) -> Unit) {
        val appContext = context.applicationContext
        getCached(appContext, platform)?.let {
            onReady(it)
            return
        }

        // Show a neutral letter placeholder immediately while fetching.
        onReady(buildFallbackIcon(appContext, platform))

        val shouldFetch = synchronized(pendingCallbacks) {
            memoryCache[platform.id]?.let { cached ->
                mainHandler.post { onReady(cached) }
                return
            }
            val list = pendingCallbacks[platform.id]
            if (list != null) {
                list.add(onReady)
                false
            } else {
                pendingCallbacks[platform.id] = mutableListOf(onReady)
                true
            }
        }
        if (!shouldFetch) return

        executor.execute {
            val downloaded = try {
                fetchFavicon(platform.host)?.let { raw ->
                    roundCorners(raw).also { rounded ->
                        saveToDisk(appContext, platform.id, rounded)
                    }
                }
            } catch (_: Exception) {
                null
            }

            val callbacks = synchronized(pendingCallbacks) {
                if (downloaded != null) {
                    memoryCache[platform.id] = downloaded
                }
                pendingCallbacks.remove(platform.id).orEmpty()
            }

            if (downloaded != null) {
                ShortcutHelper.updatePinnedShortcutIfPresent(appContext, platform, downloaded)
                mainHandler.post {
                    callbacks.forEach { it(downloaded) }
                }
            }
        }
    }

    fun getOrFallback(context: Context, platform: Platform): Bitmap {
        return getCached(context, platform) ?: buildFallbackIcon(context, platform)
    }

    private fun fetchFavicon(host: String): Bitmap? {
        val candidates = if (host.equals("reddit.com", ignoreCase = true)) {
            listOf(
                "https://www.google.com/s2/favicons?domain=$host&sz=128",
                "https://$host/apple-touch-icon.png",
                "https://$host/favicon.ico",
            )
        } else {
            listOf(
                "https://$host/apple-touch-icon.png",
                "https://www.google.com/s2/favicons?domain=$host&sz=128",
                "https://$host/favicon.ico",
            )
        }
        for (urlString in candidates) {
            val bitmap = downloadBitmap(urlString)
            if (bitmap != null) {
                return bitmap
            }
        }
        return null
    }

    private fun downloadBitmap(urlString: String): Bitmap? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 15_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36")
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            connection.inputStream.use { BitmapFactory.decodeStream(it) }
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun saveToDisk(context: Context, platformId: String, bitmap: Bitmap) {
        val file = iconFile(context, platformId)
        file.parentFile?.mkdirs()
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    private fun iconFile(context: Context, platformId: String): File {
        return File(File(context.filesDir, "favicons"), "$platformId.png")
    }

    private fun roundCorners(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        if (w <= 0 || h <= 0) return source
        val output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        val radius = minOf(w, h) * 0.22f
        canvas.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), radius, radius, paint)
        return output
    }

    private fun buildFallbackIcon(context: Context, platform: Platform): Bitmap {
        val size = 128
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(context, R.color.accent_soft)
        }
        canvas.drawRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), 32f, 32f, bgPaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(context, R.color.accent)
            textSize = 54f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        val letter = platform.name.firstOrNull()?.uppercaseChar()?.toString() ?: "?"
        val y = size / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(letter, size / 2f, y, textPaint)
        return bitmap
    }
}
