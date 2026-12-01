package com.peartv.launcher.ui.launcher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.Dp
import com.peartv.launcher.domain.model.TvApp
import com.peartv.launcher.domain.repository.LaunchOrigin

/**
 * PRODUCT_SPEC.md §3.1 — the general app grid below the top shelf.
 *
 * `GridCells.FixedSize(TileWidth)` — not `Fixed(N)` — computes however many
 * columns fit at exactly [TileWidth] each, matching the `peartv` reference's
 * `repeat(auto-fill, 200px)` and (crucially) keeping tiles here pixel-
 * identical to the top-shelf tray's tiles, which use the same constant.
 *
 * `FixedSize` only computes *how many* columns fit — it doesn't center the
 * resulting block, so any leftover width (when column-count × tile-width
 * doesn't exactly fill the available space) sat as dead space on the right,
 * reading as off-center. `Arrangement.spacedBy(TileSpacing,
 * Alignment.CenterHorizontally)` centers each row's tiles as a group
 * instead, confirmed on-device (Decisions Log: "Grid centering").
 *
 * Grid Reordering & Folders — renders [LauncherGridItem] (App or Folder), not
 * a raw [TvApp] list, and threads [editMode] through to every tile for the
 * jiggle/dim/active visuals (`AppTile`/`FolderTile`'s own docs). Only the
 * item matching [EditModeState.activeId] is reachable for D-pad navigation
 * while [EditModeState.isActive] is true — see `LauncherScreen`'s root key
 * handling, which consumes every direction press as a move command instead
 * of letting Compose's normal focus-search run.
 *
 * A long-press always opens the Options popover ([onOpenOptionsMenu]) first
 * (user-directed revision — see `LauncherViewModel`'s class doc); Edit Mode
 * is one of *its* actions, not the long-press's own direct effect, so
 * long-press is wired to nothing further once already dragging.
 * [optionsMenuTargetId] drives the plain dim-only treatment on whichever
 * tile the popover is currently open on, and [onTilePositioned] reports that
 * same tile's real screen bounds so the popover knows where to anchor
 * itself (`LauncherScreen` only cares about the coordinates for that one
 * tile at a time).
 *
 * [columnCount]/[upFocusRequesters] fix a real on-device navigation bug:
 * Compose's default geometric focus search has no notion of this grid's own
 * row-major layout, so `DPAD_UP` from row 0 consistently landed on the
 * dock's *last* tile rather than the column directly above wherever focus
 * actually was — the same "geometric search is unreliable" boundary
 * PRODUCT_SPEC.md §1.3 already documents (`TopShelfRow`'s own `up` wiring to
 * the carousel/settings is the same remedy applied at a different
 * boundary). Only row 0 items (`index < columnCount`, this grid's own
 * row-major order) get an explicit `up` target — every other row already
 * has an unambiguous grid tile directly above it, so default search is left
 * alone there. [upFocusRequesters] is indexed by column, one
 * `FocusRequester` per dock tile, owned by `LauncherScreen` (not created
 * here) since `TopShelfRow` needs the very same instances to point its own
 * tiles' `down` back at this grid's row 0 — see that composable's own doc.
 *
 * A sparse dock (fewer apps than [columnCount]) has no tile directly above
 * every grid column — [upFocusRequesters] simply runs out. The target index
 * used to be `index.coerceAtMost(upFocusRequesters.size - 1)`, which sends
 * every column past the dock's own last tile to that *same* last tile
 * regardless of how far right it is — e.g. a 2-app dock under a 6-column
 * grid sent Up from columns 2 through 5 all to dock index 1. Scaling by each
 * column's relative position across the row instead
 * (`index * upFocusRequesters.size / columnCount`) spreads those columns
 * across whichever dock tiles actually exist, proportional to where the
 * column sits, rather than bunching most of the row onto one tile.
 *
 * [rowZeroFocusRequesters], unlike [upFocusRequesters], must actually be
 * *attached* here via `Modifier.focusRequester` (not just pointed at) —
 * `TopShelfRow`'s own tiles hold the other end, targeting these as their own
 * `down`. A `FocusRequester` a `focusProperties` block merely points at, but
 * that no node ever attaches to, throws `IllegalStateException` the instant
 * focus search actually tries to reach it — confirmed on-device (crashed on
 * every `DPAD_DOWN` from the dock) after an earlier pass wired these into
 * `TopShelfRow` as `down` targets but forgot this half entirely.
 *
 * [restoreFocusId], when non-null, claims real focus for the one item whose
 * id matches it — `LauncherScreen` sets this to the id of a folder that just
 * closed (`FolderScreen`'s own exit animation owns real focus the whole time
 * it's open, so Compose's default fallback has nothing of this grid's to
 * land on once it's gone; confirmed on-device it otherwise picked something
 * arbitrary nearby instead of the folder's own tile). [onRestoreFocusHandled]
 * fires once the attempt has been made (success or not — a scrolled-off-
 * screen target isn't currently composed to focus at all) so the caller can
 * clear it and not refire on an unrelated later recomposition.
 */
@Composable
fun AppGrid(
    items: List<LauncherGridItem>,
    onAppClick: (TvApp, LaunchOrigin?) -> Unit,
    onFolderClick: (String, Rect?) -> Unit,
    modifier: Modifier = Modifier,
    onAppFocused: (TvApp) -> Unit = {},
    onFolderFocused: (String) -> Unit = {},
    editMode: EditModeState = EditModeState(),
    optionsMenuTargetId: String? = null,
    onOpenOptionsMenu: () -> Unit = {},
    onTilePositioned: (LayoutCoordinates) -> Unit = {},
    columnCount: Int = 0,
    upFocusRequesters: List<FocusRequester> = emptyList(),
    rowZeroFocusRequesters: List<FocusRequester> = emptyList(),
    // Defaults to the shared tray/grid constant (Dimens.kt's own doc on
    // why tray and grid tiles normally match), but `LauncherScreen` passes
    // its own width-first, screen-width-derived size for its collapsed
    // layout (PRODUCT_SPEC.md §3.1: fit exactly 6 columns across the actual
    // measured screen width) so dock and grid tiles always match exactly.
    tileWidth: Dp = TileWidth,
    // Vertical gap between rows — defaults to the shared [TileSpacing], but
    // `LauncherScreen` passes a larger, evenly-redistributed value for its
    // collapsed layout (user-directed: any vertical space left over once
    // tiles are correctly sized by width should spread across the gaps
    // between the dock and grid rows, not sit as one dead margin) —
    // horizontal spacing is untouched, only this row-to-row rhythm flexes.
    rowSpacing: Dp = TileSpacing,
    restoreFocusId: String? = null,
    onRestoreFocusHandled: () -> Unit = {},
    state: LazyGridState = rememberLazyGridState(),
) {
    val restoreFocusRequester = remember { FocusRequester() }
    LaunchedEffect(restoreFocusId) {
        if (restoreFocusId != null) {
            runCatching { restoreFocusRequester.requestFocus() }
            onRestoreFocusHandled()
        }
    }
    LazyVerticalGrid(
        columns = GridCells.FixedSize(tileWidth),
        state = state,
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(TileSpacing, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(rowSpacing),
        contentPadding = PaddingValues(
            horizontal = ScreenSafeAreaHorizontal,
            vertical = ScreenSafeAreaVertical,
        ),
    ) {
        itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
            val isActiveDrag = editMode.isActive && editMode.activeId == item.id
            val isDimmed = editMode.isActive && !isActiveDrag
            val isOptionsMenuTarget = optionsMenuTargetId == item.id
            val isRowZero = index < columnCount
            val upTarget = if (isRowZero && upFocusRequesters.isNotEmpty() && columnCount > 0) {
                val proportionalIndex = (index * upFocusRequesters.size / columnCount).coerceIn(0, upFocusRequesters.size - 1)
                upFocusRequesters.getOrNull(proportionalIndex)
            } else {
                null
            }
            val ownFocusRequester = if (isRowZero) rowZeroFocusRequesters.getOrNull(index) else null
            val tileModifier = Modifier.width(tileWidth).aspectRatio(TileAspectRatio)
                .let { base -> if (ownFocusRequester != null) base.focusRequester(ownFocusRequester) else base }
                .let { base -> if (upTarget != null) base.focusProperties { up = upTarget } else base }
                .let { base -> if (item.id == restoreFocusId) base.focusRequester(restoreFocusRequester) else base }
            val longPress: (() -> Unit)? = if (!editMode.isActive) onOpenOptionsMenu else null
            val positioned: (LayoutCoordinates) -> Unit = if (isOptionsMenuTarget) onTilePositioned else ({})

            when (item) {
                is LauncherGridItem.AppItem -> AppTile(
                    app = item.app,
                    onClick = { origin -> if (!editMode.isActive) onAppClick(item.app, origin) },
                    onFocus = { onAppFocused(item.app) },
                    onLongPress = longPress,
                    isEditMode = editMode.isActive,
                    isActiveDrag = isActiveDrag,
                    isDimmed = isDimmed,
                    isOptionsMenuTarget = isOptionsMenuTarget,
                    jigglePhaseSeed = item.id.hashCode(),
                    onPositioned = positioned,
                    modifier = tileModifier,
                )
                is LauncherGridItem.FolderItem -> FolderTile(
                    folder = item,
                    onClick = { rect -> if (!editMode.isActive) onFolderClick(item.id, rect) },
                    onFocus = { onFolderFocused(item.id) },
                    onLongPress = longPress,
                    isEditMode = editMode.isActive,
                    isActiveDrag = isActiveDrag,
                    isDimmed = isDimmed,
                    isOptionsMenuTarget = isOptionsMenuTarget,
                    jigglePhaseSeed = item.id.hashCode(),
                    onPositioned = positioned,
                    modifier = tileModifier,
                )
            }
        }
    }
}
