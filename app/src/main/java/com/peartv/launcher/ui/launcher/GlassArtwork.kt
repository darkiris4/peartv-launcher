package com.peartv.launcher.ui.launcher

import com.peartv.launcher.ui.motion.rememberKenBurnsProgress
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.tv.material3.MaterialTheme
import com.peartv.launcher.data.image.BlurredArtworkCache
import com.peartv.launcher.ui.theme.ambientPanelTint

/** The color stops of a full-height vertical gradient drawn over the artwork. */
typealias ArtworkFade = Array<Pair<Float, Color>>

/**
 * What glass chrome can draw in place of a live blur of the hero: the artwork
 * blurred once, the [pan] the sharp copy is drawn with (null when it holds
 * still), and the [fades] laid over it. Fades stay fixed to the screen while
 * the image moves beneath them, exactly as they do over the sharp artwork.
 */
class GlassArtwork(
    val image: ImageBitmap,
    val pan: State<Float>?,
    val fades: List<ArtworkFade>,
    val clear: ImageBitmap? = null,
)

/** Where the hero publishes its [GlassArtwork] for the panels drawn over it. */
class GlassArtworkHost {
    var artwork by mutableStateOf<GlassArtwork?>(null)

    /** False while the hero is collapsing or collapsed, when only a capture of the screen is accurate. */
    var heroResting by mutableStateOf(false)

    /** True while the artwork sits on its own surface, out of reach of any capture of the screen. */
    var surfaceActive by mutableStateOf(false)
}

val LocalGlassArtworkHost = staticCompositionLocalOf<GlassArtworkHost?> { null }

/**
 * Publishes the blurred copy of [model] for as long as this stays composed and
 * [active]. While nothing is published, as during a slide between two images,
 * panels blur the screen live.
 */
@Composable
fun PublishGlassArtwork(model: String, active: Boolean, pan: State<Float>?, fades: List<ArtworkFade>) {
    val host = LocalGlassArtworkHost.current ?: return
    if (!LocalRenderTuning.current.cachedGlass) return
    val context = LocalContext.current
    val frosted = BlurredArtworkCache.frosted
    val image by produceState(frosted.peek(model)?.asImageBitmap(), model) {
        value = frosted.load(context, model)?.asImageBitmap()
    }
    val liquid = LocalRenderTuning.current.liquidGlass
    val clear by produceState<ImageBitmap?>(null, model, liquid) {
        value = if (liquid) BlurredArtworkCache.clear.load(context, model)?.asImageBitmap() else null
    }
    DisposableEffect(host, image, clear, active, pan, fades) {
        val published = image?.takeIf { active }?.let { GlassArtwork(it, pan, fades, clear) }
        if (published != null) host.artwork = published
        onDispose {
            if (published != null && host.artwork === published) host.artwork = null
        }
    }
}

/**
 * A full-screen panning artwork: [sharp] draws it within the app window, with
 * the pan it is given. With the surface experiment on, an artwork that is
 * [settled] on a resting hero moves to its own surface instead, and the glass
 * over it holds still, since following the pan would redraw the window.
 */
@Composable
fun PanningArtwork(
    model: String,
    settled: Boolean,
    sharp: @Composable (pan: State<Float>) -> Unit,
) {
    val host = LocalGlassArtworkHost.current
    val onSurface = LocalRenderTuning.current.artSurface && settled && host?.heroResting == true
    if (onSurface) {
        PublishGlassArtwork(model, active = true, pan = null, fades = topShelfFades())
        // The in-window copy stays underneath, unmoving, until the surface has
        // loaded and covers it.
        val still = remember { mutableFloatStateOf(0f) }
        sharp(still)
        SurfaceArtwork(model, startAt = 0f)
    } else {
        val pan = rememberKenBurnsProgress()
        PublishGlassArtwork(model, settled, pan, topShelfFades())
        sharp(pan)
    }
}

/**
 * The fades the Top Shelf lays along its bottom edge: the blend into the page
 * and, with [textScrim], the darker band behind the title.
 */
@Composable
fun topShelfFades(textScrim: Boolean = true): List<ArtworkFade> {
    val page = MaterialTheme.ambientPanelTint()
    val scrim = MaterialTheme.colorScheme.scrim
    return remember(page, scrim, textScrim) {
        listOfNotNull(
            featheredEdgeStops(color = page, start = 1f - VignetteBottomFraction, end = 1f),
            if (textScrim) {
                featheredEdgeStops(
                    color = scrim,
                    start = 1f - TopShelfTextScrimFraction,
                    end = 1f,
                    maxAlpha = TopShelfTextScrimMaxAlpha,
                )
            } else {
                null
            },
        )
    }
}
