package com.peartv.launcher.data.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.LruCache
import coil.imageLoader
import coil.request.ImageRequest
import coil.size.Scale
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A sixth of a 1080p screen: the blur removes the detail the smaller copy loses. */
private const val Width = 320
private const val Height = 180

/** Three box passes of this radius approximate a Gaussian of about 15 screen pixels. */
private const val BoxRadius = 2
private const val BoxPasses = 3

private const val CachedImages = 12

/**
 * Small, pre-blurred copies of artwork, cropped to the screen's shape as
 * `ContentScale.Crop` would crop it. Each image is decoded and blurred once, on
 * a background thread; nothing is read back from the GPU.
 */
object BlurredArtworkCache {

    private val cache = LruCache<String, Bitmap>(CachedImages)

    fun peek(model: String): Bitmap? = cache.get(model)

    suspend fun load(context: Context, model: String): Bitmap? {
        cache.get(model)?.let { return it }
        val request = ImageRequest.Builder(context)
            .data(model)
            .size(Width, Height)
            .scale(Scale.FILL)
            .allowHardware(false)
            .build()
        val drawable = context.imageLoader.execute(request).drawable ?: return null
        return withContext(Dispatchers.Default) {
            runCatching { blur(crop(drawable)) }.getOrNull()
        }?.also { cache.put(model, it) }
    }

    private fun crop(drawable: Drawable): Bitmap {
        val sourceWidth = drawable.intrinsicWidth.coerceAtLeast(1)
        val sourceHeight = drawable.intrinsicHeight.coerceAtLeast(1)
        val scale = max(Width.toFloat() / sourceWidth, Height.toFloat() / sourceHeight)
        val drawnWidth = sourceWidth * scale
        val drawnHeight = sourceHeight * scale
        val source = Bitmap.createBitmap(sourceWidth, sourceHeight, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, sourceWidth, sourceHeight)
        drawable.draw(Canvas(source))
        val result = Bitmap.createBitmap(Width, Height, Bitmap.Config.ARGB_8888)
        val destination = RectF(
            (Width - drawnWidth) / 2f,
            (Height - drawnHeight) / 2f,
            (Width + drawnWidth) / 2f,
            (Height + drawnHeight) / 2f,
        )
        Canvas(result).drawBitmap(source, null, destination, Paint(Paint.FILTER_BITMAP_FLAG))
        return result
    }

    private fun blur(bitmap: Bitmap): Bitmap {
        var source = IntArray(Width * Height)
        var target = IntArray(Width * Height)
        bitmap.getPixels(source, 0, Width, 0, 0, Width, Height)
        repeat(BoxPasses) {
            boxPass(source, target, lines = Height, length = Width, lineStep = Width, step = 1)
            boxPass(target, source, lines = Width, length = Height, lineStep = 1, step = Width)
        }
        bitmap.setPixels(source, 0, Width, 0, 0, Width, Height)
        bitmap.prepareToDraw()
        return bitmap
    }

    /** One running-sum box blur along each line, repeating the edge pixels past either end. */
    private fun boxPass(from: IntArray, to: IntArray, lines: Int, length: Int, lineStep: Int, step: Int) {
        val window = 2 * BoxRadius + 1
        for (line in 0 until lines) {
            val start = line * lineStep
            var red = 0
            var green = 0
            var blue = 0
            for (offset in -BoxRadius..BoxRadius) {
                val pixel = from[start + offset.coerceIn(0, length - 1) * step]
                red += pixel shr 16 and 0xFF
                green += pixel shr 8 and 0xFF
                blue += pixel and 0xFF
            }
            for (index in 0 until length) {
                // Rounded, not truncated: truncation loses brightness on
                // every one of the six passes.
                val half = window / 2
                to[start + index * step] = (0xFF shl 24) or
                    (((red + half) / window) shl 16) or
                    (((green + half) / window) shl 8) or
                    ((blue + half) / window)
                val entering = from[start + (index + BoxRadius + 1).coerceAtMost(length - 1) * step]
                val leaving = from[start + (index - BoxRadius).coerceAtLeast(0) * step]
                red += (entering shr 16 and 0xFF) - (leaving shr 16 and 0xFF)
                green += (entering shr 8 and 0xFF) - (leaving shr 8 and 0xFF)
                blue += (entering and 0xFF) - (leaving and 0xFF)
            }
        }
    }
}
