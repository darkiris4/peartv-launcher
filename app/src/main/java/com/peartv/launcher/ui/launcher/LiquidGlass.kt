package com.peartv.launcher.ui.launcher

import android.graphics.Matrix
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.compose.ui.geometry.Size

/**
 * The shape of the glass, in pixels of a 1920 wide screen: an almost clear
 * pane whose narrow rounded edge pulls in the artwork from well outside it,
 * under a bright rim lit from the top left. Colour is left as it is and no
 * dark tint is laid over it.
 */
object LiquidGlassSpec {
    /** Standard deviation of the blur behind the pane. */
    const val Frost = 2f
    const val EdgeWidth = 21f
    const val Bend = 96f
    const val RimLight = 0.93f
    const val RimWidth = 2.6f
    const val InnerGlow = 0.24f

    /** White laid over dark artwork so the pane stays visible. */
    const val DarkArtworkLift = 0.05f

    /** Standard deviation of the blur behind the app grid and the collapsed tray. */
    const val CollapsedSoftness = 21f

    /** How much of that blurred artwork shows through the dark theme's grid tint. */
    const val GridShowThrough = 0.70f

    /** The same for the collapsed tray. */
    const val TrayShowThrough = 0.80f
}

/** How one kind of pane is shaped, in pixels of a 1920 wide screen. */
data class GlassLook(
    val frost: Float,
    val edgeWidth: Float,
    val bend: Float,
    val rimLight: Float,
    val glow: Float,
)

/** The dock, tray and status panel. */
val DockGlass = GlassLook(
    LiquidGlassSpec.Frost, LiquidGlassSpec.EdgeWidth, LiquidGlassSpec.Bend,
    LiquidGlassSpec.RimLight, LiquidGlassSpec.InnerGlow,
)

/** Control Center and the Options popover: a frosted pane with a bright rim and no bending. */
val MenuGlass = GlassLook(frost = 13f, edgeWidth = 0f, bend = 0f, rimLight = 1f, glow = 0f)

private const val ReferenceWidth = 1920f

private const val Source = """
uniform shader content;
uniform float2 origin;
uniform float2 size;
uniform float radius;
uniform float edgeWidth;
uniform float bend;
uniform float rimLight;
uniform float rimWidth;
uniform float glow;
uniform float lift;
uniform float2 lowest;
uniform float2 highest;
uniform float4 tint;

half4 main(float2 position) {
    float2 relative = position - origin - size * 0.5;
    float2 q = abs(relative) - (size * 0.5 - radius);
    float distance = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
    float coverage = clamp(0.5 - distance, 0.0, 1.0);
    if (coverage <= 0.0) return half4(0.0);

    float2 normal = (q.x > 0.0 && q.y > 0.0) ? normalize(q)
        : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
    normal *= sign(relative);
    float depth = max(-distance, 0.0);
    float edge = edgeWidth > 0.0 ? clamp(1.0 - depth / edgeWidth, 0.0, 1.0) : 0.0;
    float2 reached = position + normal * (bend * pow(edge, 2.2));
    // Nothing exists past the screen's edge for the pane to bend into view.
    // Premultiplied throughout: the picture may be see-through, as while it
    // fades, and what lies behind the pane has to keep showing.
    float4 pane = float4(content.eval(clamp(reached, lowest, highest)));

    float luminance = dot(pane.rgb / max(pane.a, 0.001), float3(0.2126, 0.7152, 0.0722));
    float raise = lift * (1.0 - smoothstep(0.2, 0.6, luminance));
    pane = float4(1.0) * raise + pane * (1.0 - raise);

    float facing = -(normal.x * 0.45 + normal.y * 0.9);
    float lit = 0.18 + 0.82 * max(facing, 0.0) + 0.45 * max(-facing, 0.0);
    float highlight = clamp(
        clamp(1.0 - depth / rimWidth, 0.0, 1.0) * lit * rimLight + edge * edge * max(facing, 0.0) * glow,
        0.0, 1.0);
    pane = float4(1.0) * highlight + pane * (1.0 - highlight);
    pane = float4(tint.rgb, 1.0) * tint.a + pane * (1.0 - tint.a);
    return half4(clamp(pane, 0.0, 1.0) * coverage);
}
"""

/**
 * One pane's shader. The pane covers [size] with corners of [radius], placed at
 * `origin` within whatever supplies the picture behind it.
 *
 * `amount` takes the pane from a flat, tinted frost at 0 to clear glass at 1:
 * bending, rim, glow and lift grow with it while the tint fades out.
 */
class LiquidGlassShader {
    private val shader = RuntimeShader(Source)

    fun shape(
        size: Size,
        radius: Float,
        screen: Size,
        paneX: Float,
        paneY: Float,
        originX: Float = 0f,
        originY: Float = 0f,
        amount: Float = 1f,
        frostTint: Int = 0,
        restingTint: Int = 0,
        look: GlassLook = DockGlass,
    ) {
        val unit = screen.width / ReferenceWidth
        // The screen's edges in the coordinates the picture is supplied in.
        shader.setFloatUniform("lowest", originX - paneX + 0.5f, originY - paneY + 0.5f)
        shader.setFloatUniform(
            "highest",
            originX - paneX + screen.width - 0.5f,
            originY - paneY + screen.height - 0.5f,
        )
        shader.setFloatUniform("origin", originX, originY)
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("radius", radius.coerceAtMost(minOf(size.width, size.height) / 2f))
        shader.setFloatUniform("edgeWidth", look.edgeWidth * unit)
        shader.setFloatUniform("bend", look.bend * unit * amount)
        shader.setFloatUniform("rimLight", look.rimLight * amount)
        shader.setFloatUniform("rimWidth", LiquidGlassSpec.RimWidth * unit)
        shader.setFloatUniform("glow", look.glow * amount)
        shader.setFloatUniform("lift", LiquidGlassSpec.DarkArtworkLift * amount)
        // The tint eases from the frost's own to the one clear glass keeps, so
        // text on a menu stays readable over bright artwork.
        val fade = android.graphics.Color.alpha(frostTint) * (1f - amount) +
            android.graphics.Color.alpha(restingTint) * amount
        val colour = if (android.graphics.Color.alpha(restingTint) > 0 && amount >= 0.5f) restingTint else frostTint
        shader.setFloatUniform(
            "tint",
            android.graphics.Color.red(colour) / 255f,
            android.graphics.Color.green(colour) / 255f,
            android.graphics.Color.blue(colour) / 255f,
            fade / 255f,
        )
    }

    /** The pane over a picture given as a shader in the pane's own coordinates. */
    fun over(picture: Shader): Shader {
        shader.setInputShader("content", picture)
        return shader
    }

    /** The pane as an effect over a layer's own content, blurred to [deviation] first. */
    fun effect(deviation: Float): RenderEffect {
        // The platform takes a blur radius; this is the radius for that deviation.
        val radius = ((deviation - 0.5f) / 0.57735f).coerceAtLeast(0.1f)
        return RenderEffect.createChainEffect(
            RenderEffect.createRuntimeShaderEffect(shader, "content"),
            RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP),
        )
    }

    /** How far outside a pane its edge, or a blur of [deviation], reaches for the picture. */
    fun reach(screenWidth: Float, amount: Float, deviation: Float, look: GlassLook = DockGlass): Float =
        maxOf((look.bend * amount + 8f) * screenWidth / ReferenceWidth, 2f * deviation)
}

/**
 * Maps a bitmap stretched over a [screen]-sized hero, scaled by [scale] about
 * the centre and moved by the drift, into the coordinates of a pane at [paneX], [paneY].
 */
fun Matrix.placeArtwork(
    bitmapWidth: Int,
    bitmapHeight: Int,
    screen: Size,
    scale: Float,
    driftX: Float,
    driftY: Float,
    paneX: Float,
    paneY: Float,
) {
    setScale(screen.width / bitmapWidth, screen.height / bitmapHeight)
    postScale(scale, scale, screen.width / 2f, screen.height / 2f)
    postTranslate(driftX - paneX, driftY - paneY)
}
