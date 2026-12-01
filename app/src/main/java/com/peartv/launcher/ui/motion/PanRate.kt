package com.peartv.launcher.ui.motion

import androidx.compose.runtime.State
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.staticCompositionLocalOf

/** Pan steps per second for the ambient artwork motion; 0 holds it still. */
val LocalPanRate = staticCompositionLocalOf<State<Int>> { mutableIntStateOf(DefaultPanRate) }

const val DefaultPanRate = 30
