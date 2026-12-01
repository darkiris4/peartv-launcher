package com.peartv.launcher.ui.launcher

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember

/**
 * Edit Mode's oscillation for one tile, running from -1 to 1 and offset by
 * [seed] so neighbouring tiles fall out of step. The animation exists only
 * while [active]: an infinite transition requests a frame on every vsync even
 * when nothing reads its value, so one per idle tile keeps the main thread
 * awake.
 */
@Composable
fun jigglePhase(active: Boolean, seed: Int): State<Float> {
    if (!active) return remember { mutableFloatStateOf(0f) }
    return rememberInfiniteTransition(label = "jiggle").animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(JiggleLoopMillis, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
            initialStartOffset = StartOffset(seed.mod(JiggleLoopMillis)),
        ),
        label = "jigglePhase",
    )
}
