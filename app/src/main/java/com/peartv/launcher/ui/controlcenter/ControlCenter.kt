package com.peartv.launcher.ui.controlcenter

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.withFrameNanos
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.peartv.launcher.ui.launcher.backdropBlur
import com.peartv.launcher.ui.launcher.isLiquidGlass
import com.peartv.tvkit.sound.LocalTvSounds
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val PanelWidth = 304.dp
private val Gap = 10.dp
private val ColumnWidth = (PanelWidth - Gap) / 2
private val CapsuleHeight = 56.dp
private val SquareHeight = CapsuleHeight * 2 + Gap
private val TileCorner = 28.dp
private val RoundSize = 60.dp
private val DropIn = 16.dp

private val FocusedText = Color(0xFF111111)
private val PaneTint = Color.Black.copy(alpha = 0.32f)
private val SolidPane = Color(0xE61C1C1E)

private val TimeFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())
private val DateFormat = DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.getDefault())

/**
 * tvOS-style Control Center: glass tiles, no panel behind them, under the
 * status panel's place at the top right, over a dimmed home screen. Back
 * closes it and focus cannot leave it. The tiles are glass over [backdropLayer],
 * the same picture the tray and the status panel use.
 */
@Composable
fun ControlCenter(
    backdropLayer: GraphicsLayer,
    onClose: () -> Unit,
    onOpenAppSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val sounds = LocalTvSounds.current
    BackHandler {
        sounds?.onBack()
        onClose()
    }

    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 420f)) }

    val now by produceState(LocalTime.now(), LocalDate.now()) {
        while (true) {
            value = LocalTime.now()
            delay(15_000L)
        }
    }
    val remaining by produceState(SleepControls.remainingMinutes(context)) {
        while (true) {
            value = SleepControls.remainingMinutes(context)
            delay(15_000L)
        }
    }
    var message by remember { mutableStateOf<String?>(null) }
    var caption by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        // A request made before the first layout is dropped; wait one frame.
        withFrameNanos { }
        first.requestFocus()
    }

    // Opens a system screen and closes Control Center behind it.
    val open: (String) -> Unit = { action ->
        val started = runCatching {
            context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        if (started) onClose() else message = "Not available on this TV"
    }

    Box(modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = shown.value.coerceIn(0f, 1f) * 0.6f }
                .background(Color.Black),
        )
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.TopEnd) {
            Column(
                Modifier
                    .width(PanelWidth)
                    .graphicsLayer {
                        alpha = shown.value.coerceIn(0f, 1f)
                        translationY = (shown.value - 1f) * DropIn.toPx()
                        // No offscreen layer: its bounds would cut off the picture the glass bends into view.
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    }
                    .focusProperties { onExit = { cancelFocusChange() } }
                    .focusGroup(),
                verticalArrangement = Arrangement.spacedBy(Gap),
            ) {
                Header(backdropLayer, now.format(TimeFormat), LocalDate.now().format(DateFormat))
                Row(horizontalArrangement = Arrangement.spacedBy(Gap)) {
                    Tile(
                        backdropLayer, "Sleep", null, Glyph.Moon,
                        Modifier.width(ColumnWidth).height(SquareHeight).focusRequester(first),
                        corner = TileCorner, square = true,
                    ) {
                        when {
                            SleepControls.lockScreen(context) -> onClose()
                            runCatching { context.startActivity(SleepControls.adminRequest(context)) }.isSuccess -> onClose()
                            else -> message = "Turn on device admin: ${SleepControls.adminCommand(context)}"
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(Gap)) {
                        Tile(
                            backdropLayer, "Wi-Fi", connection(context), Glyph.Wifi,
                            Modifier.width(ColumnWidth).height(CapsuleHeight),
                        ) { open(Settings.ACTION_WIFI_SETTINGS) }
                        Tile(
                            backdropLayer, "Sleep timer", if (remaining > 0) "$remaining min" else "Off", Glyph.Timer,
                            Modifier.width(ColumnWidth).height(CapsuleHeight),
                        ) {
                            SleepControls.cycleTimer(context, remaining)
                            if (!SleepControls.isAdmin(context)) message = "Needs device admin to lock the screen"
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Gap)) {
                    Tile(
                        backdropLayer, "Sound", null, Glyph.Speaker,
                        Modifier.width(ColumnWidth).height(CapsuleHeight),
                    ) { open(Settings.ACTION_SOUND_SETTINGS) }
                    Tile(
                        backdropLayer, "Display", null, Glyph.Display,
                        Modifier.width(ColumnWidth).height(CapsuleHeight),
                    ) { open(Settings.ACTION_DISPLAY_SETTINGS) }
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    RoundButton(backdropLayer, "Bluetooth", Glyph.Bluetooth, onFocus = { caption = it }) {
                        open(Settings.ACTION_BLUETOOTH_SETTINGS)
                    }
                    RoundButton(backdropLayer, "Android Settings", Glyph.Gear, onFocus = { caption = it }) {
                        open(Settings.ACTION_SETTINGS)
                    }
                    RoundButton(backdropLayer, "PearTV Settings", Glyph.Tiles, onFocus = { caption = it }) {
                        onClose()
                        onOpenAppSettings()
                    }
                }
                Text(
                    text = message ?: caption.orEmpty(),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().height(40.dp),
                )
            }
        }
    }
}

@Composable
private fun Header(layer: GraphicsLayer, time: String, date: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .pane(layer, TileCorner, focused = false)
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Text(text = time, color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.SemiBold)
        Text(text = date, color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodyMedium)
    }
}

/** A tile: glass until focused, then solid white with dark text. */
@Composable
private fun Tile(
    layer: GraphicsLayer,
    title: String,
    subtitle: String?,
    glyph: Glyph,
    modifier: Modifier,
    corner: Dp = CapsuleHeight / 2,
    square: Boolean = false,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val sounds = LocalTvSounds.current
    val main = if (focused) FocusedText else Color.White
    val secondary = if (focused) FocusedText else Color.White.copy(alpha = 0.7f)
    val body = Modifier
        .then(modifier)
        .pane(layer, corner, focused)
        .onFocusChanged {
            if (it.isFocused && !focused) sounds?.onFocusMoved()
            focused = it.isFocused
        }
        .clickable(interactionSource = null, indication = null) {
            sounds?.onSelect()
            onClick()
        }
    if (square) {
        Column(body.padding(18.dp), verticalArrangement = Arrangement.SpaceBetween) {
            GlyphIcon(glyph, main, 32.dp)
            Text(text = title, color = main, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
    } else {
        Row(
            body.padding(start = 16.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GlyphIcon(glyph, main, 22.dp)
            Column {
                Text(text = title, color = main, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                if (subtitle != null) Text(text = subtitle, color = secondary, fontSize = 12.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun RoundButton(
    layer: GraphicsLayer,
    label: String,
    glyph: Glyph,
    onFocus: (String?) -> Unit,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val sounds = LocalTvSounds.current
    Box(
        Modifier
            .size(RoundSize)
            .pane(layer, RoundSize / 2, focused)
            .onFocusChanged {
                if (it.isFocused && !focused) sounds?.onFocusMoved()
                focused = it.isFocused
                onFocus(if (it.isFocused) label else null)
            }
            .clickable(interactionSource = null, indication = null) {
                sounds?.onSelect()
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        GlyphIcon(glyph, if (focused) FocusedText else Color.White, 26.dp)
    }
}

/** The surface of every tile: clear glass over the picture, or solid white while focused. */
@Composable
private fun Modifier.pane(layer: GraphicsLayer, corner: Dp, focused: Boolean): Modifier = when {
    focused -> this.background(Color.White, RoundedCornerShape(corner))
    isLiquidGlass() -> this.backdropBlur(layer, Color.Transparent, cornerRadius = corner, restingTint = PaneTint)
    else -> this.background(SolidPane, RoundedCornerShape(corner))
}

/** What the Wi-Fi tile says: the kind of connection, not the network's name. */
private fun connection(context: Context): String {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val capabilities = manager.getNetworkCapabilities(manager.activeNetwork)
    return when {
        capabilities == null -> "Offline"
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Connected"
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
        else -> "Connected"
    }
}
