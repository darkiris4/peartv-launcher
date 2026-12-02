package com.peartv.launcher.ui.launcher

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import android.graphics.Paint
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asAndroidBitmap
import android.graphics.Shader
import android.graphics.PorterDuff
import android.graphics.Matrix
import android.graphics.LinearGradient
import android.graphics.ComposeShader
import android.graphics.BitmapShader
import com.peartv.launcher.ui.motion.kenBurnsScale
import com.peartv.launcher.ui.motion.kenBurnsOffset
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.tv.material3.MaterialTheme
import com.peartv.launcher.ui.theme.ambientPanelTint
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Appearance > Transparency Effects (default `true`, matches this app's look
 * before the setting existed). `false` skips the live `RenderEffect` blur
 * pass in [backdropBlur] entirely — not just visually cheaper but genuinely
 * cheaper: that pass is a real, measured `RenderThread` cost on the reference
 * Shield TV Pro hardware — and pushes [glassTint] to [SolidPanelAlpha]
 * instead of its usual translucent value, matching the setting row's own
 * "more solid look" description. Provided once, near the app root
 * (`MainActivity`), from `SettingsViewModel.transparencyEffectsEnabled`.
 */
val LocalTransparencyEffectsEnabled = staticCompositionLocalOf { true }

/**
 * Blur radius for the dock and status pill while the hero is expanded. Kept
 * small — Apple's Liquid Glass softens what's behind it, it doesn't obliterate
 * it; a large radius plus any tint reads as a heavy frosted slab rather than
 * glass (user-reported "way too strong").
 */
val DockBlurRadius: Dp = 14.dp

/** Heavier radius once the hero has collapsed: the dock/grid then sit over a *frozen* still of the last hero frame (see [BackdropCapture]), which should read as an abstract wash rather than a recognisable image. */
val CollapsedBlurRadius: Dp = 72.dp

/**
 * Heavier blur for the full-screen Settings backdrop — a still snapshot with
 * no moving art to hold legibility against, so it can read as a more fully
 * frosted panel than the dock's own motion-tuned blur.
 */
val SettingsBlurRadius: Dp = 17.5.dp

/**
 * Linear factor [backdropBlur] shrinks the captured region by before blurring
 * it. A blur removes the detail the smaller copy loses, and the pass runs over
 * a sixteenth of the pixels, which matters when the content behind the glass
 * is moving and the blur is redone on every frame.
 */
private const val BlurDownscale = 4f

/**
 * Records the content it wraps into [layer] once per draw pass, then draws
 * it normally, so translucent chrome positioned as a *later sibling* of this
 * composable ([TopShelfRow], [StatusBar], [GridBackdrop]) can redraw a live,
 * `RenderEffect`-blurred crop of it via [backdropBlur].
 *
 * Replaces the earlier decoded-bitmap `Toolkit.blur` pipeline
 * (`BlurredArtwork`/`DockBackdrop`, deleted) and its hand-rolled
 * `ContentScale.Crop` geometry (`positionAwareBackdropCrop`, deleted): the
 * API-30 platform limitation that forced blurring a re-decoded copy of a
 * known artwork URL — rather than the composited frame itself — no longer
 * applies now the reference hardware runs Android 15. A live capture also
 * gives every tier real glass, not just Tier 3's rotating channel art.
 *
 * Only the hero/carousel layer is captured, not the whole launcher: the
 * chrome that reads the capture is drawn afterwards and outside it, so there
 * is no layer drawing itself, and the grid/dock tiles behind the panels
 * aren't blur-worthy content anyway.
 *
 * [capturing] is false once the hero has fully collapsed off screen (its
 * [content] is empty by then). Recording stops, so [layer] keeps the last
 * frame it saw — the dock/grid backdrops then blur that frozen still rather
 * than an empty layer, which is what lets the collapsed home surface still
 * show a heavily-blurred ghost of the last hero image beneath it.
 */
@Composable
fun BackdropCapture(
    layer: GraphicsLayer,
    capturing: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier.drawWithContent {
            if (capturing) {
                // Render the hero *through* the layer, which also leaves the
                // layer holding this frame for the blur consumers.
                layer.record { this@drawWithContent.drawContent() }
                drawLayer(layer)
            } else {
                // Still fading out — draw it live so the collapse cross-
                // dissolve is visible; the layer keeps its last full frame.
                drawContent()
            }
        },
        content = content,
    )
}

/**
 * Draws a `RenderEffect` Gaussian blur of the region of [source] (recorded
 * by [BackdropCapture]) that sits behind this element on screen, then [tint]
 * over it. The caller composes its own content on top.
 *
 * The crop is done by translating the whole captured layer by this element's
 * negative window origin into a panel-sized scratch layer — no reproduction
 * of `ContentScale.Crop` math against a bitmap, since the capture already is
 * the on-screen composite. [TileMode.Clamp] on the blur avoids a transparent
 * halo where the kernel reaches past the scratch layer's own edges.
 */
fun Modifier.backdropBlur(
    source: GraphicsLayer,
    tint: Color,
    blurRadius: Dp = DockBlurRadius,
    cornerRadius: Dp? = null,
    overlay: Boolean = false,
    restingTint: Color = Color.Transparent,
    look: GlassLook = DockGlass,
): Modifier = composed {
    val transparencyEffectsEnabled = LocalTransparencyEffectsEnabled.current
    val scratch = rememberGraphicsLayer()
    val density = LocalDensity.current
    var originInWindow by remember { mutableStateOf(Offset.Zero) }
    val host = LocalGlassArtworkHost.current
    val windowSize = LocalWindowInfo.current.containerSize
    val display = LocalContext.current.resources.displayMetrics
    // A popup is a window of its own: it measures from the screen, and what
    // lies behind it is the whole screen, not its own small window.
    val screen = if (overlay) IntSize(display.widthPixels, display.heightPixels) else windowSize
    // Clear glass replaces the light frosted panel and eases into the heavy
    // collapsed frost as the blur grows towards it.
    val collapsed = collapsedBlurRadius()
    val amount = if (cornerRadius != null && isLiquidGlass()) liquidAmount(blurRadius, collapsed) else 0f
    val liquid = amount > 0f
    val pane = remember(liquid) { if (liquid) LiquidGlassShader() else null }
    val panePaint = remember { Paint() }
    val paneMatrix = remember { Matrix() }
    // The pre-blurred copy matches only the light blur over a resting hero.
    val cached = host?.artwork?.takeIf {
        transparencyEffectsEnabled && host.heroResting && blurRadius <= DockBlurRadius + 0.5.dp && look == DockGlass
    }
    this
        .onGloballyPositioned {
            originInWindow = if (overlay) it.positionOnScreen() else it.positionInWindow()
        }
        .drawWithCache {
            if (pane != null && cornerRadius != null) {
                val radius = cornerRadius.toPx()
                val screenWidth = screen.width.toFloat()
                val clear = cached?.clear?.asAndroidBitmap()
                if (cached != null && clear != null) {
                    pane.shape(
                        size, radius, screen.toSize(), originInWindow.x, originInWindow.y,
                        restingTint = restingTint.toArgb(), look = look,
                    )
                    val picture = BitmapShader(clear, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                    val fades = fadeShader(cached.fades, screen.height.toFloat())
                    return@drawWithCache onDrawBehind {
                        val progress = cached.pan?.value ?: 0f
                        val drift = if (cached.pan != null) {
                            kenBurnsOffset(progress, screen.toSize())
                        } else {
                            Offset.Zero
                        }
                        paneMatrix.placeArtwork(
                            clear.width, clear.height, screen.toSize(), kenBurnsScale(progress),
                            drift.x, drift.y, originInWindow.x, originInWindow.y,
                        )
                        picture.setLocalMatrix(paneMatrix)
                        // The fades stay fixed to the screen while the image moves beneath them.
                        panePaint.shader = pane.over(
                            if (fades == null) {
                                picture
                            } else {
                                paneMatrix.setTranslate(-originInWindow.x, -originInWindow.y)
                                fades.setLocalMatrix(paneMatrix)
                                ComposeShader(picture, fades, PorterDuff.Mode.SRC_OVER)
                            },
                        )
                        drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, panePaint) }
                    }
                }
                // Live: the capture, with a margin for the edge and the blur to draw on.
                val frost = look.frost * screenWidth / 1920f
                // The deviation the quarter-size frosted blur would have here.
                val frosted = (0.57735f * blurRadius.toPx() / BlurDownscale + 0.5f) * BlurDownscale
                val remaining = 1f - amount
                val deviation = frost + (frosted - frost).coerceAtLeast(0f) * remaining * remaining
                val reach = ceil(pane.reach(screenWidth, amount, deviation, look)).toInt()
                // Only what is on screen is recorded: beyond it the layer would
                // be empty, and the blur would draw that darkness into the pane.
                val left = (originInWindow.x - reach).coerceAtLeast(0f).toInt()
                val top = (originInWindow.y - reach).coerceAtLeast(0f).toInt()
                val right = ceil(originInWindow.x + size.width + reach).toInt().coerceAtMost(screen.width)
                val bottom = ceil(originInWindow.y + size.height + reach).toInt().coerceAtMost(screen.height)
                val area = IntSize((right - left).coerceAtLeast(0), (bottom - top).coerceAtLeast(0))
                pane.shape(
                    size, radius, screen.toSize(), originInWindow.x, originInWindow.y,
                    originInWindow.x - left, originInWindow.y - top, amount, tint.toArgb(),
                    restingTint.toArgb(), look,
                )
                scratch.renderEffect = pane.effect(deviation).asComposeRenderEffect()
                scratch.clip = true
                return@drawWithCache onDrawBehind {
                    if (area.width > 0 && area.height > 0) {
                        scratch.record(size = area) {
                            translate(-left.toFloat(), -top.toFloat()) { drawLayer(source) }
                        }
                        translate(left - originInWindow.x, top - originInWindow.y) { drawLayer(scratch) }
                    }
                }
            }
            if (cached != null) {
                return@drawWithCache onDrawBehind {
                    drawCachedArtwork(cached, originInWindow, screen.toSize())
                    drawRect(tint)
                }
            }
            if (!transparencyEffectsEnabled) {
                // Skips the RenderEffect capture/blur below entirely, not
                // just its visual result — see LocalTransparencyEffectsEnabled's
                // own doc.
                return@drawWithCache onDrawBehind { drawRect(tint) }
            }
            val radiusPx = with(density) { blurRadius.toPx() } / BlurDownscale
            scratch.renderEffect = BlurEffect(radiusPx, radiusPx, TileMode.Clamp)
            scratch.clip = true
            val target = IntSize(
                ceil(size.width / BlurDownscale).toInt(),
                ceil(size.height / BlurDownscale).toInt(),
            )
            onDrawBehind {
                if (target.width > 0 && target.height > 0) {
                    scratch.record(size = target) {
                        scale(1f / BlurDownscale, pivot = Offset.Zero) {
                            translate(-originInWindow.x, -originInWindow.y) {
                                drawLayer(source)
                            }
                        }
                    }
                    clipRect {
                        scale(BlurDownscale, pivot = Offset.Zero) {
                            drawLayer(scratch)
                        }
                    }
                }
                drawRect(tint)
            }
        }
}

/**
 * Draws the part of [artwork] that lies behind an element at [origin] on a
 * [screen]-sized hero. Reading the pan here redraws only the element's own
 * layer when the artwork moves.
 */
private fun DrawScope.drawCachedArtwork(artwork: GlassArtwork, origin: Offset, screen: Size) {
    val progress = artwork.pan?.value ?: 0f
    val drift = if (artwork.pan != null) kenBurnsOffset(progress, screen) else Offset.Zero
    clipRect {
        translate(-origin.x, -origin.y) {
            withTransform({
                translate(drift.x, drift.y)
                scale(kenBurnsScale(progress), pivot = Offset(screen.width / 2f, screen.height / 2f))
            }) {
                drawImage(
                    image = artwork.image,
                    dstSize = IntSize(screen.width.roundToInt(), screen.height.roundToInt()),
                    filterQuality = FilterQuality.Low,
                )
            }
            artwork.fades.forEach { stops ->
                drawRect(
                    brush = Brush.verticalGradient(colorStops = stops, startY = 0f, endY = screen.height),
                    size = screen,
                )
            }
        }
    }
}

/**
 * Clips a panel to [shape], except under clear glass: its shader draws its own
 * outline and has to read the picture from beyond it, which a clip would cut off.
 */
@Composable
fun Modifier.panelClip(shape: Shape, liquid: Boolean = isLiquidGlass()): Modifier =
    if (liquid) this else clip(shape)

/** How much of the clear glass a panel blurred by [blurRadius] shows: 1 at the dock's light blur, 0 collapsed. */
fun liquidAmount(blurRadius: Dp, collapsed: Dp): Float =
    ((collapsed - blurRadius) / (collapsed - DockBlurRadius)).coerceIn(0f, 1f)

/**
 * The blur behind the app grid and the collapsed tray: [CollapsedBlurRadius],
 * or under clear glass the radius that gives [LiquidGlassSpec.CollapsedSoftness],
 * where the sharper artwork shows.
 */
@Composable
fun collapsedBlurRadius(): Dp {
    if (!isLiquidGlass()) return CollapsedBlurRadius
    val screenWidth = LocalWindowInfo.current.containerSize.width
    val deviation = LiquidGlassSpec.CollapsedSoftness * screenWidth / 1920f
    // The inverse of the deviation a quarter-size frosted blur has.
    val radius = (deviation / BlurDownscale - 0.5f) / 0.57735f * BlurDownscale
    return with(LocalDensity.current) { radius.toDp() }
}

/** True when panels are drawn as clear glass, which brings its own rim and needs no tint. */
@Composable
fun isLiquidGlass(): Boolean =
    LocalRenderTuning.current.liquidGlass && LocalTransparencyEffectsEnabled.current

/** The vertical [fades] over a screen of [height] as one shader, or null when there are none. */
private fun fadeShader(fades: List<ArtworkFade>, height: Float): Shader? = fades
    .map { stops ->
        LinearGradient(
            0f, 0f, 0f, height,
            IntArray(stops.size) { stops[it].second.toArgb() },
            FloatArray(stops.size) { stops[it].first },
            Shader.TileMode.CLAMP,
        ) as Shader
    }
    .reduceOrNull { below, above -> ComposeShader(below, above, PorterDuff.Mode.SRC_OVER) }

/**
 * Translucent material tint for glass chrome drawn over [backdropBlur].
 *
 * Split by theme (user-reported: the panels read as blurred in dark mode but
 * flat in light mode). A dark tint over a dark blur reads as frosted glass at
 * a fairly high alpha; a *light* tint at the same alpha just washes the blur
 * out to a flat pane. So the light-mode value goes the other way — more
 * transparent — and leans on the blur itself plus the panel's own top-edge
 * highlight to define the surface.
 */
@Composable
fun glassTint(): Color {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val alpha = if (LocalTransparencyEffectsEnabled.current) {
        if (isDark) TranslucentPanelAlpha else TranslucentPanelAlphaLight
    } else {
        SolidPanelAlpha
    }
    return MaterialTheme.ambientPanelTint().copy(alpha = alpha)
}
