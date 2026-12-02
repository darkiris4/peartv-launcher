package com.peartv.launcher.ui.launcher

import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.peartv.launcher.ui.controlcenter.Glyph
import com.peartv.launcher.ui.controlcenter.GlyphIcon
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.peartv.tvkit.focus.tvOSFocusable
import kotlinx.coroutines.delay

/**
 * Grid Reordering & Folders — the small anchored "liquid glass" popover a
 * long-press opens on whatever tile currently has focus
 * (`design/editHomeScreen.png`, user-directed model replacing the original
 * double-long-press design). Two top-level rows — Edit Home Screen / Move
 * to… — plus Delete App (red, per user direction) as a third; "Move to…"
 * drills into a folder list + "+ New Folder" in place, going back to the
 * root two/three rows on Back rather than closing the whole popover in one
 * step (see [onDismiss] below) — there's no explicit Cancel row, matching
 * the design reference.
 *
 * With clear glass on, the popover is a pane of the same glass as the tray,
 * drawn over the hero's captured picture ([backdropLayer]); otherwise it is
 * a plain opaque surface.
 *
 * [tileBoundsInWindow] is the long-pressed tile's real on-screen bounds, in
 * absolute window pixels (`LauncherScreen` captures this via
 * `onGloballyPositioned`/`positionInWindow()` on that one tile). Positioning
 * itself is a real [Popup] with a custom [PopupPositionProvider]
 * ([TileAnchoredPositionProvider]) rather than a plain `Modifier.offset` —
 * needed so a tile near the *bottom* of the screen (or in the dock, which
 * this project's own collapsing-hero design can put anywhere from near the
 * top to near the bottom of the screen) still gets a popover that's
 * fully on-screen: `calculatePosition` receives the popover's real measured
 * size and the window's real size in the same pass, so both the right edge
 * and the bottom edge can be clamped correctly, not just the one a simpler
 * `Modifier.offset` approach could account for.
 *
 * Back is handled via [Popup]'s own `dismissOnBackPress`/`onDismissRequest`,
 * not `LauncherScreen`'s outer `BackHandler` — confirmed on-device that a
 * `Popup` on Android owns its own window and swallows the Back key inside
 * it when `dismissOnBackPress = false`, meaning the outer `BackHandler`
 * (registered against the *activity's* dispatcher) never even sees the
 * press while this is showing. [onDismiss] steps back out of "Move to…"
 * first, matching the design's drill-down, and only closes the popover
 * entirely from the root two/three rows.
 */
@Composable
fun OptionsMenu(
    isInsideFolder: Boolean,
    isFolderTarget: Boolean,
    folders: List<LauncherGridItem.FolderItem>,
    tileBoundsInWindow: IntRect,
    onEditHomeScreen: () -> Unit,
    onMoveToFolder: (String) -> Unit,
    onNewFolder: () -> Unit,
    onEjectFromFolder: () -> Unit,
    onDeleteApp: () -> Unit,
    onDismiss: () -> Unit,
    backdropLayer: GraphicsLayer,
) {
    var showMoveTo by remember { mutableStateOf(false) }

    val density = LocalDensity.current
    val liquid = isLiquidGlass()
    // Clear glass reads the picture beyond its own edge, which a window cut to
    // the pane's size would not draw; the window gets a margin for it.
    val bleed = if (liquid) GlassBleed else 0.dp
    val positionProvider = remember(tileBoundsInWindow, density, bleed) {
        val marginPx = with(density) { 16.dp.roundToPx() }
        TileAnchoredPositionProvider(
            tileBoundsInWindow, marginPx, with(density) { bleed.roundToPx() }, with(density) { PopoverRaise.roundToPx() },
        )
    }
    val shape = RoundedCornerShape(PopoverCorner)

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = { if (showMoveTo) showMoveTo = false else onDismiss() },
        properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = false),
    ) {
        // Plain opaque surface, no tint/border — the earlier translucent
        // "liquid glass" popover treatment was removed per the Decisions
        // Log's "§3.1.1 'liquid glass' tray/pill styling — removed" entry.
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .padding(bleed)
                .width(220.dp)
                .shadow(14.dp, shape, clip = false, ambientColor = Color.Black.copy(alpha = 0.3f), spotColor = Color.Black.copy(alpha = 0.3f))
                .panelClip(shape, liquid)
                .then(
                    if (liquid) {
                        Modifier
                            .backdropBlur(
                                backdropLayer,
                                tint = Color.Transparent,
                                cornerRadius = PopoverCorner,
                                overlay = true,
                                restingTint = Color.Black.copy(alpha = 0.31f),
                                look = MenuGlass,
                            )
                            .border(2.dp, Color.White.copy(alpha = 0.5f), shape)
                    } else {
                        Modifier.background(MaterialTheme.colorScheme.surface)
                    },
                )
                .padding(8.dp),
        ) {
            if (!showMoveTo) {
                OptionRow(text = "Edit Home Screen", glyph = Glyph.Display, iconSlot = true, onClick = onEditHomeScreen, requestInitialFocus = true)
                // Folders can't nest into another folder or be deleted the
                // same way an app is (Decisions Log-equivalent, user-
                // directed) — a folder target only ever gets to rearrange.
                if (!isFolderTarget) {
                    OptionRow(text = "Move to…", iconSlot = true, trailingChevron = true, onClick = { showMoveTo = true })
                    OptionRow(text = "Delete App", glyph = Glyph.Remove, iconSlot = true, textColor = MaterialTheme.colorScheme.error, onClick = onDeleteApp)
                }
            } else {
                if (isInsideFolder) {
                    OptionRow(text = "Home Screen", onClick = onEjectFromFolder, requestInitialFocus = true)
                }
                folders.forEachIndexed { index, folder ->
                    OptionRow(
                        text = folder.name,
                        onClick = { onMoveToFolder(folder.id) },
                        requestInitialFocus = !isInsideFolder && index == 0,
                    )
                }
                OptionRow(
                    text = "+ New Folder",
                    onClick = onNewFolder,
                    requestInitialFocus = !isInsideFolder && folders.isEmpty(),
                )
            }
        }
    }
}

/** Room around the clear glass popover for the edge to draw the picture beyond it. */
private val GlassBleed = 56.dp

private val PopoverCorner = 19.dp
private val RowCorner = 14.dp
private val RowHeight = 31.dp

/** How far above the pressed tile's top edge the popover starts, so it overlaps the dock's rim. */
private val PopoverRaise = 30.dp

private class TileAnchoredPositionProvider(
    private val tileBounds: IntRect,
    private val marginPx: Int,
    private val bleedPx: Int,
    private val raisePx: Int,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val contentWidth = popupContentSize.width - 2 * bleedPx
        val contentHeight = popupContentSize.height - 2 * bleedPx
        val fitsRight = tileBounds.right + marginPx + contentWidth <= windowSize.width
        val x = if (fitsRight) {
            tileBounds.right + marginPx
        } else {
            (tileBounds.left - marginPx - contentWidth).coerceAtLeast(0)
        }
        val maxY = (windowSize.height - contentHeight - marginPx).coerceAtLeast(0)
        val y = (tileBounds.top - raisePx).coerceIn(0, maxY)
        return IntOffset(x - bleedPx, y - bleedPx)
    }
}

/** A single row — background flips to a solid highlight on focus (no scale/tilt, unlike `tvOSFocusable`'s usual grid-tile treatment: matches the flat, list-style focus indication in `design/editHomeScreen.png`). */
@Composable
private fun OptionRow(
    text: String,
    modifier: Modifier = Modifier,
    trailingChevron: Boolean = false,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    glyph: Glyph? = null,
    iconSlot: Boolean = false,
    requestInitialFocus: Boolean = false,
    onClick: () -> Unit,
) {
    var isFocused by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    // onSurface/surface, not hardcoded White/Black — confirmed on-device
    // this row was invisible in light theme (a solid white highlight is no
    // contrast at all against light theme's own already-light surface).
    // onSurface/surface are opposite-luminance in *both* schemes by
    // definition (`Theme.kt`), so this pairing reads correctly either way.
    // On clear glass the focused row is solid white with dark text, in both
    // themes: the pane is dark glass whichever theme is on.
    val glass = isLiquidGlass()
    val focusedBackground = if (glass) Color.White else MaterialTheme.colorScheme.onSurface
    val backgroundColor by animateColorAsState(
        targetValue = if (isFocused) focusedBackground else Color.Transparent,
        label = "optionRowBackground",
    )
    val contentColor = when {
        isFocused -> if (glass) GlassFocusedText else MaterialTheme.colorScheme.surface
        glass && textColor == MaterialTheme.colorScheme.onSurface -> Color.White
        else -> textColor
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .height(RowHeight)
            .clip(RoundedCornerShape(RowCorner))
            .background(backgroundColor)
            .focusRequester(focusRequester)
            .tvOSFocusable(
                focusedScale = 1f,
                cornerRadius = RowCorner,
                // onSurface, not the Color.White default — same reasoning as
                // focusedBackground above: a white glow reads fine against
                // dark theme's near-black popover but disappears against
                // light theme's near-white one.
                glowColor = MaterialTheme.colorScheme.onSurface,
                // The white row is the focus; a lifted shadow beside it adds nothing.
                elevateOnFocus = !glass,
                onFocusChange = { isFocused = it },
                onClick = onClick,
            )
            .padding(horizontal = 10.dp),
    ) {
        if (glyph != null) {
            GlyphIcon(glyph, contentColor, 14.dp)
        } else if (iconSlot) {
            Spacer(Modifier.width(14.dp))
        }
        if (glyph != null || iconSlot) Spacer(Modifier.width(7.dp))
        Text(text = text, color = contentColor, fontSize = 11.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        if (trailingChevron) {
            Text(text = "›", color = contentColor, fontSize = 13.sp)
        }
    }

    if (requestInitialFocus) {
        LaunchedEffect(Unit) {
            // A long-press fires its callback the instant the hold threshold
            // elapses (see tvOSFocusable's doc) — the key that opened this
            // popover may still be physically down for a moment after that.
            // This short buffer gives it time to actually release before
            // this row claims real focus, so that release doesn't land here
            // and misfire as an accidental click on whatever's focused first
            // (confirmed on-device without this: "New Folder" fired itself
            // the instant the menu appeared).
            delay(InitialFocusGraceMillis)
            focusRequester.requestFocus()
        }
    }
}

private const val InitialFocusGraceMillis = 350L

private val GlassFocusedText = Color(0xFF111111)
