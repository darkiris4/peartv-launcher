package com.peartv.launcher.ui.launcher

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import com.peartv.launcher.domain.model.TileLayers
import com.peartv.tvkit.focus.TvTilt
import com.peartv.tvkit.motion.LocalReduceMotion
import com.peartv.tvkit.motion.TvSprings

/** Parallax shift per degree of tilt, in dp. Negative slides against the tilt. */
private const val BackgroundShiftPerDegree = -0.15f
private const val MiddleShiftPerDegree = 0.2f
private const val ForegroundShiftPerDegree = 0.45f

/** Overscan that keeps the background's shift from uncovering a tile edge. */
private const val BackgroundScale = 1.08f

/** How far the front layers rise toward the viewer while the tile holds focus. */
private const val FocusedMiddleScale = 1.02f
private const val FocusedForegroundScale = 1.05f

/**
 * [layers] stacked back to front. Each follows [tilt] by its own amount, and
 * the front layers rise slightly while [focused].
 */
@Composable
fun LayeredTileArt(
    layers: TileLayers,
    tilt: State<TvTilt>,
    focused: Boolean,
    contentDescription: String,
) {
    val lift by animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = if (LocalReduceMotion.current) snap() else TvSprings.ElevationFocusGain,
        label = "tileLayerLift",
    )
    Layer(layers.background, tilt, BackgroundShiftPerDegree, { BackgroundScale }, contentDescription)
    layers.middle?.let {
        Layer(it, tilt, MiddleShiftPerDegree, { 1f + (FocusedMiddleScale - 1f) * lift }, null)
    }
    Layer(layers.foreground, tilt, ForegroundShiftPerDegree, { 1f + (FocusedForegroundScale - 1f) * lift }, null)
}

@Composable
private fun Layer(
    bitmap: Bitmap,
    tilt: State<TvTilt>,
    shiftPerDegree: Float,
    scale: () -> Float,
    contentDescription: String?,
) {
    Image(
        bitmap = remember(bitmap) { bitmap.asImageBitmap() },
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationX = tilt.value.rotationY * shiftPerDegree * density
                translationY = -tilt.value.rotationX * shiftPerDegree * density
                scaleX = scale()
                scaleY = scaleX
            },
    )
}
