package com.peartv.launcher.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private val Bars = listOf(
    Color(0xFFBFBFBF), Color(0xFFBFBF00), Color(0xFF00BFBF), Color(0xFF00BF00),
    Color(0xFFBF00BF), Color(0xFFBF0000), Color(0xFF0000BF),
)

private val Reversed = listOf(
    Color(0xFF0000BF), Color.Black, Color(0xFFBF00BF), Color.Black,
    Color(0xFF00BFBF), Color.Black, Color(0xFFBFBFBF),
)

/**
 * The standard colour bars for setting up a TV's colour, tint and contrast: seven
 * bars, a reversed strip beneath them and a ramp from black to white. Any key closes it.
 */
@Composable
fun ColorBars(onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .focusRequester(focus)
                .focusable()
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyUp) onClose()
                    true
                },
        ) {
            Row(Modifier.fillMaxWidth().weight(0.67f)) { Bars.forEach { Box(Modifier.weight(1f).fillMaxSize().background(it)) } }
            Row(Modifier.fillMaxWidth().weight(0.08f)) { Reversed.forEach { Box(Modifier.weight(1f).fillMaxSize().background(it)) } }
            Row(Modifier.fillMaxWidth().weight(0.25f)) {
                for (step in 0..15) {
                    val level = step / 15f
                    Box(Modifier.weight(1f).fillMaxSize().background(Color(level, level, level)))
                }
            }
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}
