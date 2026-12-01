package com.peartv.launcher.ui.motion

import kotlinx.coroutines.flow.first
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import com.peartv.tvkit.motion.LocalReduceMotion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.abs
import kotlinx.coroutines.delay

/** How much the image scales up at the peak of each Ken Burns cycle — subtle, per user direction. `ContentScale.Crop` already fills the container at 1x, so this scale is exactly the overscan margin the accompanying pan has to drift within without ever revealing an edge. */
private const val KenBurnsMaxScale = 1.06f

/** Fraction of the image's own size the slow pan drifts by, per axis — small enough to stay safely inside the zoom margin [KenBurnsMaxScale] provides. */
private const val KenBurnsPanFraction = 0.02f

/** Half a 60Hz frame: waking this much early makes a step land on the intended vsync. */
private const val HalfFrameMillis = 8L

/** One full zoom-in-then-out cycle — slow and long on purpose (real Ken Burns pacing, not a UI micro-interaction). */
private const val KenBurnsCycleMillis = 14000

/**
 * A slow, continuous, looping zoom+pan on whatever this modifier is applied
 * to — real tvOS's own ambient motion for Top Shelf artwork while it holds
 * focus (a Ken Burns effect, not true multi-layer parallax: this project's
 * backdrop art is a single flat image per app/program, and there's no
 * Android equivalent of a multi-layer icon/art format to derive real depth
 * parallax from — see the tvOS design-parity ledger's "layered image depth"
 * finding, a platform/ecosystem constraint, not something this modifier can
 * work around).
 *
 * Respects [LocalReduceMotion] — this is exactly the kind of ambient
 * depth-simulation effect Apple's own Reduce Motion guidance calls out, so
 * it's skipped entirely (no scale/pan at all, `this` returned unchanged)
 * when that's on, mirroring `TvFocusable.kt`'s own tilt-skip for the same
 * setting.
 *
 * Callers rely on being recomposed fresh per new image (`Crossfade`/
 * `AnimatedContent`'s own per-target-state composition, already the case
 * at every call site this is used from — `HeroBanner`'s backdrop,
 * `ContentCarousel`'s `PosterBackdrop`) for the cycle to restart per image;
 * this modifier has no explicit restart key of its own.
 *
 * `clip = true` in the [graphicsLayer] block below is load-bearing, not
 * decorative: [androidx.compose.ui.graphics.GraphicsLayerScope]'s `clip`
 * defaults to `false`, so a scaled-up layer paints beyond its own layout
 * bounds rather than being confined to them. Confirmed on-device: without
 * it, the zoomed image bled past the hero's own bottom edge — outside
 * where the (unscaled, fixed-bounds) Top Shelf vignette actually covers —
 * and peeked out right above the dock. Same fix `TvFocusable.kt`'s own
 * `graphicsLayer` already uses for exactly this reason.
 */
@Composable
fun Modifier.kenBurns(): Modifier = composed {
    val progress = rememberKenBurnsProgress()
    this.kenBurnsTransform(progress)
}

/**
 * The bare 0..1 progress [kenBurns] drives its own [graphicsLayer] transform
 * from — split out so a second draw target (`ContentCarousel`'s dock-backdrop
 * blur, sourced from the same artwork as the sharp poster this progress
 * already animates) can apply the *exact same instantaneous value* via
 * [kenBurnsTransform] rather than running its own independent
 * clock. Two separate clocks, even with identical parameters, don't start in
 * phase with each other — confirmed
 * user-reported requirement: they need to share one clock, not just one
 * config, to actually stay in sync.
 *
 * Still respects [LocalReduceMotion] the same way [kenBurns] always has —
 * pinned at `0f` (no motion) rather than skipping the transform entirely, so
 * every caller can unconditionally apply [kenBurnsTransform] without its own
 * reduce-motion branch.
 */
@Composable
fun rememberKenBurnsProgress(): State<Float> {
    val reduceMotion = LocalReduceMotion.current
    if (reduceMotion) return remember { mutableFloatStateOf(0f) }

    val progress = remember { mutableFloatStateOf(0f) }
    val rate = LocalPanRate.current
    LaunchedEffect(rate) {
        // Time spent moving, so that a pan resumes where it stopped.
        var cycles = 0f
        var previousNanos = -1L
        while (true) {
            val stepsPerSecond = rate.value
            if (stepsPerSecond <= 0) {
                snapshotFlow { rate.value }.first { it > 0 }
                previousNanos = -1L
                continue
            }
            // Sleeping before asking for a frame skips the vsyncs in between,
            // while each step still lands on one.
            delay((1000L / stepsPerSecond - HalfFrameMillis).coerceAtLeast(0L))
            withFrameNanos { now ->
                if (previousNanos >= 0) cycles += (now - previousNanos) / 1_000_000f / KenBurnsCycleMillis
                previousNanos = now
                // Out and back: 0 to 1, then 1 to 0.
                progress.floatValue = 1f - abs(cycles % 2f - 1f)
            }
        }
    }
    return progress
}

/**
 * Applies [progress] (0..1, from [rememberKenBurnsProgress]) as the same
 * scale+pan transform [kenBurns] itself uses. The state is read only inside
 * the layer block, so each step updates the layer's properties without
 * recomposing or laying out the caller.
 */
fun Modifier.kenBurnsTransform(progress: State<Float>): Modifier = this.graphicsLayer {
    val value = progress.value
    val scale = kenBurnsScale(value)
    scaleX = scale
    scaleY = scale
    val offset = kenBurnsOffset(value, size)
    translationX = offset.x
    translationY = offset.y
    clip = true
}

/** The zoom about the centre at [progress]. */
fun kenBurnsScale(progress: Float): Float = 1f + (KenBurnsMaxScale - 1f) * progress

/** The drift at [progress] of artwork occupying [size]. */
fun kenBurnsOffset(progress: Float, size: Size): Offset = Offset(
    x = size.width * KenBurnsPanFraction * progress,
    y = size.height * KenBurnsPanFraction * 0.5f * progress,
)
