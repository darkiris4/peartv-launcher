package com.peartv.launcher.ui.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceControl
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.viewinterop.AndroidView
import coil.imageLoader
import coil.request.ImageRequest
import coil.size.Scale
import com.peartv.launcher.ui.motion.KenBurnsCycleMillis
import com.peartv.launcher.ui.motion.LocalPanRate
import com.peartv.launcher.ui.motion.kenBurnsOffset
import com.peartv.launcher.ui.motion.kenBurnsScale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private const val Width = 1920
private const val Height = 1080

/** How often a stopped pan looks for its rate to return. */
private const val StoppedPollMillis = 500L

/**
 * Experimental: [model] on a display layer of its own, behind the app window,
 * panned by surface transactions. The image is drawn into its buffer once;
 * each step afterwards only changes the layer's position and scale, so the app
 * window is not redrawn. The window above is cleared where the surface sits,
 * which means nothing drawn by the app can sample the artwork.
 *
 * [startAt] is the pan's position, 0 to 1, when the surface takes over.
 * Nothing is composed until the image has loaded.
 */
@Composable
fun SurfaceArtwork(model: String, startAt: Float, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val image by produceState<Bitmap?>(null, model) {
        val request = ImageRequest.Builder(context)
            .data(model)
            .size(Width, Height)
            .scale(Scale.FILL)
            .build()
        value = (context.imageLoader.execute(request).drawable as? BitmapDrawable)?.bitmap
    }
    val bitmap = image ?: return
    val rate = LocalPanRate.current
    val host = LocalGlassArtworkHost.current
    DisposableEffect(host) {
        host?.surfaceActive = true
        onDispose { host?.surfaceActive = false }
    }
    val view = remember(bitmap) { PanningSurfaceView(context, bitmap, rate, startAt) }
    AndroidView(factory = { view }, modifier = modifier.fillMaxSize())
}

private class PanningSurfaceView(
    context: Context,
    private val bitmap: Bitmap,
    private val rate: State<Int>,
    startAt: Float,
) : SurfaceView(context), SurfaceHolder.Callback, Choreographer.FrameCallback {

    private var layer: SurfaceControl? = null
    private var surface: Surface? = null
    private var cycles = startAt
    private var previousNanos = -1L

    init {
        isFocusable = false
        holder.addCallback(this)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        val child = SurfaceControl.Builder()
            .setName("PearTvArtwork")
            .setParent(surfaceControl)
            .setBufferSize(Width, Height)
            .setOpaque(true)
            .build()
        val childSurface = Surface(child)
        val canvas = childSurface.lockHardwareCanvas()
        canvas.drawBitmap(bitmap, centreCrop(), Rect(0, 0, Width, Height), null)
        childSurface.unlockCanvasAndPost(canvas)
        layer = child
        surface = childSurface
        SurfaceControl.Transaction().setLayer(child, 1).setVisibility(child, true).apply()
        place()
        previousNanos = -1L
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = place()

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        Choreographer.getInstance().removeFrameCallback(this)
        layer?.let {
            SurfaceControl.Transaction().reparent(it, null).apply()
            it.release()
        }
        surface?.release()
        layer = null
        surface = null
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (layer == null) return
        val stepsPerSecond = rate.value
        if (stepsPerSecond <= 0) {
            previousNanos = -1L
            Choreographer.getInstance().postFrameCallbackDelayed(this, StoppedPollMillis)
            return
        }
        if (previousNanos >= 0) cycles += (frameTimeNanos - previousNanos) / 1_000_000f / KenBurnsCycleMillis
        previousNanos = frameTimeNanos
        place()
        // Waking half a frame early lands the next step on the intended vsync.
        val wait = (1000L / stepsPerSecond - 8L).coerceAtLeast(0L)
        Choreographer.getInstance().postFrameCallbackDelayed(this, wait)
    }

    private fun place() {
        val child = layer ?: return
        if (width == 0 || height == 0) return
        // Out and back: 0 to 1, then 1 to 0.
        val progress = 1f - abs(cycles % 2f - 1f)
        val size = Size(width.toFloat(), height.toFloat())
        val scale = kenBurnsScale(progress)
        val drift = kenBurnsOffset(progress, size)
        SurfaceControl.Transaction()
            .setPosition(
                child,
                (1f - scale) * size.width / 2f + drift.x,
                (1f - scale) * size.height / 2f + drift.y,
            )
            .setScale(child, scale * size.width / Width, scale * size.height / Height)
            .apply()
    }

    /** The part of the bitmap `ContentScale.Crop` would show on a 16:9 screen. */
    private fun centreCrop(): Rect {
        val scale = max(Width.toFloat() / bitmap.width, Height.toFloat() / bitmap.height)
        val shownWidth = (Width / scale).roundToInt()
        val shownHeight = (Height / scale).roundToInt()
        val left = (bitmap.width - shownWidth) / 2
        val top = (bitmap.height - shownHeight) / 2
        return Rect(left, top, left + shownWidth, top + shownHeight)
    }
}
