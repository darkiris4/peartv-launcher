package com.peartv.launcher.ui.launcher

import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Switches for comparing rendering strategies on a device, read from global
 * settings when the activity starts. Each is set with
 * `adb shell settings put global <name> <value>` followed by a restart of the
 * launcher, and absent settings keep the defaults.
 *
 * @property cachedGlass `peartv_cached_glass`: glass over panning artwork draws
 *   a copy blurred once per image instead of blurring every frame.
 * @property panFps `peartv_pan_fps`: artwork pan steps per second.
 * @property idlePanFps `peartv_pan_idle_fps`: pan steps per second once
 *   [idleAfterSeconds] pass without input.
 * @property idleAfterSeconds `peartv_pan_idle_after_s`.
 * @property suspendAfterSeconds `peartv_pan_suspend_after_s`: the pan holds
 *   still after this long without input; 0 never suspends it.
 */
data class RenderTuning(
    val cachedGlass: Boolean = true,
    val panFps: Int = DefaultPanFps,
    val idlePanFps: Int = DefaultPanFps,
    val idleAfterSeconds: Int = 30,
    val suspendAfterSeconds: Int = 0,
) {
    companion object {
        const val DefaultPanFps = 30

        fun read(context: Context): RenderTuning {
            val resolver = context.contentResolver
            fun value(name: String, default: Int) = Settings.Global.getInt(resolver, name, default)
            val panFps = value("peartv_pan_fps", DefaultPanFps).coerceIn(1, 60)
            return RenderTuning(
                cachedGlass = value("peartv_cached_glass", 1) != 0,
                panFps = panFps,
                idlePanFps = value("peartv_pan_idle_fps", panFps).coerceIn(1, 60),
                idleAfterSeconds = value("peartv_pan_idle_after_s", 30).coerceAtLeast(1),
                suspendAfterSeconds = value("peartv_pan_suspend_after_s", 0).coerceAtLeast(0),
            )
        }
    }
}

val LocalRenderTuning = staticCompositionLocalOf { RenderTuning() }
