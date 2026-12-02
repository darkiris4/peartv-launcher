package com.peartv.launcher.ui.launcher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.peartv.launcher.ui.controlcenter.ProfilePicture
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private val TimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a")

/** Minute-precision display doesn't need second-by-second polling. */
private const val ClockUpdateIntervalMillis = 30_000L

/** The darkness behind the time, so it reads over white artwork as well as dark. */
private val PillTint = Color.Black.copy(alpha = 0.15f)

/** Gap between the clock text and the profile picture inside the pill. */
private val StatusBarContentSpacing = 12.dp

/** Large enough that the pill is fully rounded at its height. */
private val PillCorner = 30.dp

/**
 * PRODUCT_SPEC.md §3.1.1's clock pill (top-right corner) — same Liquid-Glass
 * treatment as `TopShelfRow`: a live `RenderEffect` blur of the hero/carousel
 * content behind it ([backdropLayer], recorded by [BackdropCapture]) plus one
 * fixed [glassTint] and [LiquidGlassTopHighlight]'s specular top edge.
 *
 * Shows the time and the profile picture and nothing to select: Control
 * Center opens from the remote (a hold of Home), not from here.
 */
@Composable
fun StatusBar(
    backdropLayer: GraphicsLayer,
    modifier: Modifier = Modifier,
) {
    var currentTime by remember { mutableStateOf(LocalTime.now().format(TimeFormatter)) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(ClockUpdateIntervalMillis)
            currentTime = LocalTime.now().format(TimeFormatter)
        }
    }

    val shape = RoundedCornerShape(PillCorner)
    val tint = glassTint()
    Box(
        modifier = modifier
            .panelClip(shape)
            .backdropBlur(backdropLayer, tint, cornerRadius = PillCorner, restingTint = PillTint),
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(StatusBarContentSpacing),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = currentTime,
                fontSize = 16.sp,
                fontWeight = FontWeight.Normal,
                color = Color.White,
            )
            ProfilePicture(32.dp)
        }
        if (!isLiquidGlass()) LiquidGlassTopHighlight()
    }
}
