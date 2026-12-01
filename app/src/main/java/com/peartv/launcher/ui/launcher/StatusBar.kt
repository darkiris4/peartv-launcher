package com.peartv.launcher.ui.launcher

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedIconButton
import androidx.tv.material3.OutlinedIconButtonDefaults
import androidx.tv.material3.Text
import com.peartv.tvkit.focus.FocusGainMillis
import com.peartv.tvkit.focus.FocusLossMillis
import com.peartv.tvkit.focus.directionFromKey
import com.peartv.tvkit.sound.LocalTvSounds
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private val TimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a")

/** Minute-precision display doesn't need second-by-second polling. */
private const val ClockUpdateIntervalMillis = 30_000L

/** Gap between the clock text and the settings gear inside the pill. */
private val StatusBarContentSpacing = 12.dp

/**
 * PRODUCT_SPEC.md §3.1.1's clock pill (top-right corner) — same Liquid-Glass
 * treatment as `TopShelfRow`: a live `RenderEffect` blur of the hero/carousel
 * content behind it ([backdropLayer], recorded by [BackdropCapture]) plus one
 * fixed [glassTint] and [LiquidGlassTopHighlight]'s specular top edge.
 *
 * Also hosts the settings entry point. [settingsFocusRequester] makes the
 * gear a real D-pad destination (user-directed: Up from the dock, through
 * `ContentCarousel` or directly, should reach Settings) — attached to the
 * gear's own `OutlinedIconButton`, whose built-in TV-material click handling
 * fires [onSettingsClick] on Center/Enter once it's focusable.
 */
@Composable
fun StatusBar(
    onSettingsClick: () -> Unit,
    backdropLayer: GraphicsLayer,
    settingsFocusRequester: FocusRequester,
    modifier: Modifier = Modifier,
    onFocusChange: (Boolean) -> Unit = {},
) {
    var currentTime by remember { mutableStateOf(LocalTime.now().format(TimeFormatter)) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(ClockUpdateIntervalMillis)
            currentTime = LocalTime.now().format(TimeFormatter)
        }
    }

    val shape = RoundedCornerShape(20.dp)
    val tint = glassTint()
    Box(
        modifier = modifier
            .panelClip(shape)
            .backdropBlur(backdropLayer, tint, cornerRadius = 20.dp),
    ) {
        Row(
            modifier = Modifier
                .padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(StatusBarContentSpacing),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = currentTime,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            var isGearFocused by remember { mutableStateOf(false) }
            val sounds = LocalTvSounds.current
            val gearRotation by animateFloatAsState(
                targetValue = if (isGearFocused) 180f else 0f,
                animationSpec = tween(if (isGearFocused) FocusGainMillis else FocusLossMillis),
                label = "settingsGearRotation",
            )
            // OutlinedIconButton, not IconButton — user-directed: a ring/outline
            // selector around the gear, not a solid filled circle. The button's
            // own default focused state fills the container solid (same color as
            // its own focused border, so the ring became invisible) — forced
            // transparent here so only the border ring shows.
            OutlinedIconButton(
                onClick = {
                    sounds?.onSelect()
                    onSettingsClick()
                },
                colors = OutlinedIconButtonDefaults.colors(focusedContainerColor = Color.Transparent),
                modifier = Modifier
                    .focusRequester(settingsFocusRequester)
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && directionFromKey(event.key) != null) {
                            sounds?.onDirectionKey(repeated = event.nativeKeyEvent.repeatCount > 0)
                        }
                        false
                    }
                    .onFocusChanged {
                        if (it.isFocused) sounds?.onFocusMoved()
                        isGearFocused = it.isFocused
                        onFocusChange(it.isFocused)
                    },
            ) {
                Icon(
                    imageVector = Icons.Filled.Settings,
                    contentDescription = "Settings",
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.graphicsLayer { rotationZ = gearRotation },
                )
            }
        }
        if (!isLiquidGlass()) LiquidGlassTopHighlight()
    }
}
