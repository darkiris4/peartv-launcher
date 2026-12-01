package com.peartv.launcher.ui.launcher

import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.staticCompositionLocalOf
import com.peartv.launcher.ui.motion.DefaultPanRate

/**
 * Switches for comparing rendering strategies on a device, read from global
 * settings when the activity starts. Each is set with
 * `adb shell settings put global <name> <value>` followed by a restart of the
 * launcher, and absent settings keep the defaults.
 *
 * @property glass `peartv_glass`: 0 draws flat tinted panels in place of glass,
 *   the reference for what the glass costs.
 * @property cachedGlass `peartv_cached_glass`: glass over panning artwork draws
 *   a copy blurred once per image instead of blurring every frame.
 * @property liquidGlass `peartv_liquid_glass`: 1 draws the dock and status
 *   panels as clear, bending glass instead of frosted panels (off by default).
 * @property artSurface `peartv_art_surface`: 1 pans resting full-screen
 *   artwork on its own display layer (experimental, off by default).
 * @property panFps `peartv_pan_fps`: artwork pan steps per second; 0 holds the
 *   artwork still.
 * @property idlePanFps `peartv_pan_idle_fps`: pan steps per second once
 *   [idleAfterSeconds] pass without input.
 * @property idleAfterSeconds `peartv_pan_idle_after_s`.
 * @property suspendAfterSeconds `peartv_pan_suspend_after_s`: the pan holds
 *   still after this long without input; 0 never suspends it.
 */
data class RenderTuning(
    val glass: Boolean = true,
    val cachedGlass: Boolean = true,
    val artSurface: Boolean = false,
    val liquidGlass: Boolean = false,
    val panFps: Int = DefaultPanRate,
    val idlePanFps: Int = DefaultPanRate,
    val idleAfterSeconds: Int = 30,
    val suspendAfterSeconds: Int = 0,
) {
    companion object {
        fun read(context: Context): RenderTuning {
            val resolver = context.contentResolver
            fun value(name: String, default: Int) = Settings.Global.getInt(resolver, name, default)
            val panFps = value("peartv_pan_fps", DefaultPanRate).coerceIn(0, 60)
            return RenderTuning(
                glass = value("peartv_glass", 1) != 0,
                cachedGlass = value("peartv_cached_glass", 1) != 0,
                artSurface = value("peartv_art_surface", 0) != 0,
                liquidGlass = value("peartv_liquid_glass", 0) != 0,
                panFps = panFps,
                idlePanFps = value("peartv_pan_idle_fps", panFps).coerceIn(0, 60),
                idleAfterSeconds = value("peartv_pan_idle_after_s", 30).coerceAtLeast(1),
                suspendAfterSeconds = value("peartv_pan_suspend_after_s", 0).coerceAtLeast(0),
            )
        }
    }
}

val LocalRenderTuning = staticCompositionLocalOf { RenderTuning() }
