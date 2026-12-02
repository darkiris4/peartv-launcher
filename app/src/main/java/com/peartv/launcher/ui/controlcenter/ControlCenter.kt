package com.peartv.launcher.ui.controlcenter

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import com.peartv.launcher.ui.launcher.MenuGlass
import com.peartv.launcher.ui.launcher.isLiquidGlass
import com.peartv.tvkit.sound.LocalTvSounds
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val ColumnWidth = 112.dp
private val Gap = 10.dp
private val PanelWidth = ColumnWidth * 2 + Gap
private val CapsuleHeight = 49.dp
private val SquareHeight = CapsuleHeight * 2 + Gap
private val TileCorner = 26.dp
private val RoundSize = 48.dp
private val DropIn = 16.dp
private val HeaderTop = 31.dp
private val HeaderButton = 28.dp
private val HeaderGap = 27.dp

private val FocusedText = Color(0xFF111111)
private val PaneTint = Color.Black.copy(alpha = 0.47f)
private val SolidPane = Color(0xE61C1C1E)
private val WifiBlue = Color(0xFF3B9BFF)

/** Android's Do Not Disturb screen, and the global search screen; either may be missing on a TV build. */
private const val DoNotDisturbSettings = "android.settings.ZEN_MODE_PRIORITY_SETTINGS"
private const val GlobalSearch = "android.search.action.GLOBAL_SEARCH"

/** Android TV Settings' screen for pairing a remote, controller or other accessory. */
private const val AddAccessory = "com.android.tv.settings/.accessories.AddAccessoryActivity"

private val TimeFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())

/**
 * tvOS-style Control Center: glass tiles, no panel behind them, under the
 * status row's place at the top right, over a slightly dimmed home screen. Back
 * closes it and focus cannot leave it. The tiles are glass over [backdropLayer],
 * the same picture the tray and the status panel use.
 */
@Composable
fun ControlCenter(
    backdropLayer: GraphicsLayer,
    onClose: () -> Unit,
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
    var remaining by remember { mutableIntStateOf(SleepControls.remainingMinutes(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000L)
            remaining = SleepControls.remainingMinutes(context)
        }
    }
    var message by remember { mutableStateOf<String?>(null) }
    var caption by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    // The sleep timer's lengths replace the tiles while this is open; Back closes it first.
    var sleepMenu by remember { mutableStateOf(false) }
    val timerTile = remember { FocusRequester() }
    val menuFirst = remember { FocusRequester() }
    BackHandler(enabled = sleepMenu) {
        sounds?.onBack()
        sleepMenu = false
    }
    LaunchedEffect(sleepMenu) {
        withFrameNanos { }
        runCatching { if (sleepMenu) menuFirst.requestFocus() else timerTile.requestFocus() }
    }
    LaunchedEffect(Unit) {
        // A request made before the first layout is dropped; wait one frame.
        withFrameNanos { }
        first.requestFocus()
    }

    // Opens a system screen and closes Control Center behind it.
    // Tries each screen in turn: not every TV build has every one. An entry is an
    // action, or "package/Activity" for a screen that has no action of its own.
    val open: (String) -> Unit = { screens ->
        val started = screens.split('|').any { screen ->
            runCatching {
                val intent = ComponentName.unflattenFromString(screen)?.let { Intent().setComponent(it) } ?: Intent(screen)
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.isSuccess
        }
        if (started) onClose() else message = "Not available on this TV"
    }

    Box(modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = shown.value.coerceIn(0f, 1f) * 0.2f }
                .background(Color.Black),
        )
        Box(Modifier.fillMaxSize().padding(top = HeaderTop, end = 24.dp), contentAlignment = Alignment.TopEnd) {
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
                Header(now.format(TimeFormat))
                Spacer(Modifier.height(HeaderGap - Gap))
                if (sleepMenu) {
                    SleepTimerMenu(backdropLayer, remaining, menuFirst) { minutes ->
                        SleepControls.choose(context, minutes)
                        remaining = SleepControls.remainingMinutes(context)
                        sleepMenu = false
                    }
                } else {
                Row(horizontalArrangement = Arrangement.spacedBy(Gap)) {
                    Tile(
                        backdropLayer, "Power Off", null, Glyph.Power,
                        Modifier.width(ColumnWidth).height(SquareHeight).focusRequester(first),
                        corner = TileCorner, square = true,
                    ) {
                        if (SleepControls.sleepNow(context)) onClose() else message = "Needs the PearTV System add-on"
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(Gap)) {
                        Tile(
                            backdropLayer, "Wi-Fi", connection(context), Glyph.Wifi,
                            Modifier.width(ColumnWidth).height(CapsuleHeight),
                            glyphColor = WifiBlue,
                        ) { open(Settings.ACTION_WIFI_SETTINGS) }
                        Tile(
                            backdropLayer, "Do Not\nDisturb", null, Glyph.Moon,
                            Modifier.width(ColumnWidth).height(CapsuleHeight),
                        ) { open(DoNotDisturbSettings + "|" + Settings.ACTION_SOUND_SETTINGS) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Gap)) {
                    Tile(
                        backdropLayer, "Audio", null, Glyph.Audio,
                        Modifier.width(ColumnWidth).height(CapsuleHeight),
                    ) { open(Settings.ACTION_SOUND_SETTINGS) }
                    Tile(
                        backdropLayer,
                        if (remaining > 0) "Sleep" else "Sleep\nTimer",
                        if (remaining > 0) "$remaining min" else null,
                        Glyph.Timer,
                        Modifier.width(ColumnWidth).height(CapsuleHeight).focusRequester(timerTile),
                    ) {
                        if (SleepControls.available(context)) sleepMenu = true else message = "Needs the PearTV System add-on to sleep the TV"
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    RoundButton(backdropLayer, "Controllers", Glyph.Gamepad, onFocus = { caption = it }) {
                        open(Settings.ACTION_BLUETOOTH_SETTINGS + "|" + AddAccessory + "|" + Settings.ACTION_SETTINGS)
                    }
                    RoundButton(backdropLayer, "Accessibility", Glyph.Accessibility, onFocus = { caption = it }) {
                        open(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    }
                    RoundButton(backdropLayer, "Android Settings", Glyph.Gear, onFocus = { caption = it }) {
                        open(Settings.ACTION_SETTINGS)
                    }
                    RoundButton(backdropLayer, "Search", Glyph.Search, onFocus = { caption = it }) {
                        open(GlobalSearch + "|" + Settings.ACTION_SETTINGS)
                    }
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

/**
 * The row above the tiles: the time at the panel's left edge, the Control
 * Center button (lit while it is open) and the profile picture at the right.
 */
@Composable
private fun Header(time: String) {
    Row(
        Modifier.fillMaxWidth().height(HeaderButton),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = time, color = Color.White, fontSize = 14.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(HeaderButton).background(Color.White, CircleShape), contentAlignment = Alignment.Center) {
                GlyphIcon(Glyph.Toggles, FocusedText, 16.dp)
            }
            ProfilePicture(HeaderButton)
        }
    }
}

private val PillHeight = 44.dp

/**
 * The sleep timer's lengths as glass pills, longest first, in the place of the
 * tiles; Off is listed only while a timer is running.
 */
@Composable
private fun SleepTimerMenu(
    layer: GraphicsLayer,
    remaining: Int,
    firstFocus: FocusRequester,
    onPick: (Int) -> Unit,
) {
    val labels = mapOf(120 to "2 Hours", 60 to "1 Hour", 30 to "30 Minutes", 15 to "15 Minutes")
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SleepControls.TimerMinutes.forEachIndexed { index, minutes ->
            MenuPill(
                layer, labels.getValue(minutes),
                if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
            ) { onPick(minutes) }
        }
        if (remaining > 0) MenuPill(layer, "Off", Modifier) { onPick(0) }
    }
}

/** One row of a menu: a timer glyph and a label on a fully rounded glass pill, solid white while focused. */
@Composable
private fun MenuPill(layer: GraphicsLayer, text: String, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val sounds = LocalTvSounds.current
    val main = if (focused) FocusedText else Color.White
    Row(
        modifier
            .fillMaxWidth()
            .height(PillHeight)
            .pane(layer, PillHeight / 2, focused)
            .onFocusChanged {
                if (it.isFocused && !focused) sounds?.onFocusMoved()
                focused = it.isFocused
            }
            .clickable(interactionSource = null, indication = null) {
                sounds?.onSelect()
                onClick()
            }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        GlyphIcon(Glyph.Timer, main, 22.dp)
        Text(text = text, color = main, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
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
    glyphColor: Color? = null,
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
        Column(
            body.padding(top = 21.dp, bottom = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            GlyphIcon(glyph, main, 47.dp)
            Text(text = title, color = main, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    } else {
        Row(
            body.padding(start = 10.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            GlyphIcon(glyph, if (focused) FocusedText else glyphColor ?: Color.White, 21.dp)
            Column {
                Text(text = title, color = main, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, lineHeight = 13.sp)
                if (subtitle != null) Text(text = subtitle, color = secondary, fontSize = 11.sp, maxLines = 1, lineHeight = 13.sp)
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
        GlyphIcon(glyph, if (focused) FocusedText else Color.White, 24.dp)
    }
}

/** The surface of every tile: clear glass over the picture, or solid white while focused. */
@Composable
private fun Modifier.pane(layer: GraphicsLayer, corner: Dp, focused: Boolean): Modifier = when {
    focused -> this.background(Color.White, RoundedCornerShape(corner))
    isLiquidGlass() -> this.backdropBlur(layer, Color.Transparent, cornerRadius = corner, restingTint = PaneTint, look = MenuGlass)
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

/** The profile picture: the chosen colour with the first letter of the name, or a silhouette. */
@Composable
internal fun ProfilePicture(size: Dp) {
    Profile.load(LocalContext.current)
    val colour = Profile.colour
    val initial = Profile.initial
    val photo = Profile.photo?.takeIf { Profile.style == Profile.StylePhoto }
    if (photo != null) {
        Image(
            bitmap = photo,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clip(CircleShape),
        )
        return
    }
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(colour.top, colour.bottom))),
        contentAlignment = if (initial == null) Alignment.BottomCenter else Alignment.Center,
    ) {
        if (initial == null) {
            Box(Modifier.padding(bottom = size * 0.08f).size(size * 0.7f, size * 0.46f).background(Color(0xFFD8C3A8), CircleShape))
            Box(Modifier.align(Alignment.TopCenter).padding(top = size * 0.16f).size(size * 0.38f).background(Color(0xFFD8C3A8), CircleShape))
        } else {
            Text(
                text = initial,
                color = Color.White,
                fontSize = with(LocalDensity.current) { (size * 0.48f).toSp() },
                fontWeight = FontWeight.Medium,
            )
        }
    }
}
