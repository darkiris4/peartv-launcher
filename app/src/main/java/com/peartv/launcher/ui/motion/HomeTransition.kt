package com.peartv.launcher.ui.motion

import com.peartv.tvkit.motion.LocalReduceMotion
import com.peartv.tvkit.motion.TvSprings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Scale the home surface grows to while an app opens over it. */
private const val DepartureScale = 1.15f
private const val DepartureScaleMillis = 180
private const val DepartureFadeMillis = 150

/** Scale the home surface settles back from when it is revealed again. */
private const val ReturnScale = 1.3f
private const val ReturnFadeMillis = 250

/** How long a departed surface waits for the activity to be paused before concluding that the launch failed. */
private const val FailedLaunchRecoveryMillis = 1000L

/**
 * The home surface's half of the app open and close transitions. On each
 * [launches] emission the surface zooms toward the viewer and fades; once the
 * activity has been covered and returns, it settles back down from
 * [ReturnScale] on [TvSprings.HomeReturn]. The incoming and outgoing app
 * windows are animated by the system.
 */
@Composable
fun homeTransitionModifier(launches: Flow<Unit>): Modifier {
    val reduceMotion = LocalReduceMotion.current
    val scale = remember { Animatable(1f) }
    val alpha = remember { Animatable(1f) }
    val covered = remember { booleanArrayOf(false) }
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    suspend fun settle() = coroutineScope {
        launch { scale.animateTo(1f, TvSprings.HomeReturn) }
        launch { alpha.animateTo(1f, tween(ReturnFadeMillis)) }
    }

    LaunchedEffect(launches, reduceMotion) {
        if (reduceMotion) return@LaunchedEffect
        launches.collectLatest {
            coroutineScope {
                launch { scale.animateTo(DepartureScale, tween(DepartureScaleMillis)) }
                launch { alpha.animateTo(0f, tween(DepartureFadeMillis)) }
            }
            delay(FailedLaunchRecoveryMillis)
            // A launch that went through pauses the activity at once, however
            // long the app then takes to draw.
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) settle()
        }
    }

    // Posed while hidden, so the first frame drawn on return is already the
    // start of the settle.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (reduceMotion) return@LifecycleEventEffect
        covered[0] = true
        scope.launch {
            scale.snapTo(ReturnScale)
            alpha.snapTo(0f)
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        if (!covered[0]) return@LifecycleEventEffect
        covered[0] = false
        scope.launch { settle() }
    }

    // Paused and resumed without ever being covered, as when a launch only
    // raises a chooser that is then dismissed.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (!covered[0] && alpha.value < 1f) scope.launch { settle() }
    }

    return Modifier.graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
        this.alpha = alpha.value
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }
}
