package com.peartv.launcher.ui.launcher

import com.peartv.launcher.ui.motion.LocalPanRate
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.SideEffect
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.peartv.launcher.domain.model.ChannelProgram
import com.peartv.launcher.domain.model.AppChannel
import com.peartv.launcher.domain.model.TmdbBackdrop
import com.peartv.launcher.domain.model.TvApp
import com.peartv.tvkit.focus.DpadDirection
import com.peartv.tvkit.focus.LocalLastDpadDirection
import com.peartv.tvkit.focus.directionFromKey
import com.peartv.tvkit.motion.LocalReduceMotion
import com.peartv.tvkit.motion.TvSprings
import com.peartv.launcher.ui.theme.ambientBackground
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/**
 * PRODUCT_SPEC.md §3.1 — hero (backdrop + metadata) with the top-shelf tray
 * overlapping its lower edge, then the app grid below.
 *
 * [backdropLayer] is a single shared `GraphicsLayer` owned by `MainActivity`
 * — the hero/carousel (Layer 1) is wrapped in [BackdropCapture], recording
 * itself into that layer every frame; the tray, and `StatusBar` (a sibling
 * of this whole screen, up in `MainActivity`), each redraw a live
 * `RenderEffect`-blurred crop of it via `Modifier.backdropBlur`. See
 * `BackdropBlur.kt` for why this replaced the old decoded-bitmap
 * `Toolkit.blur`/`DockBackdrop` plumbing entirely.
 *
 * Structural hierarchy matches `../hamtv/public/index.html` (the separate,
 * unrenamed sibling web-prototype project this was originally reverse-
 * engineered from — see `PRODUCT_SPEC.md` §3.1.1 — not this project): the hero
 * container ([HeroBanner]) never contains cards — it's purely a backdrop/
 * metadata surface that reacts to the focused app. The tray ([TopShelfRow])
 * is a sibling, positioned via [Alignment.BottomCenter] inside the same
 * [Box] so it visually overlaps the hero's bottom edge without being a child
 * of it.
 *
 * Owns the shared "last D-pad direction" state that [com.peartv.tvkit.focus.tvOSFocusable]
 * reads to pick each tile's tilt origin (§1.2) — captured once here via
 * `onPreviewKeyEvent` rather than duplicated per tile.
 *
 * Collapsing-header behavior (Decisions Log: "Hero/tray collapse-on-grid-
 * focus"): hero, tray, and the grid each animate independently off
 * [expansionProgress] — expanded (focus is on a tray tile) and collapsed
 * (focus is in the grid) — see the hero `Box`'s own doc, below, for the
 * three-layer mechanics.
 *
 * Grid Reordering & Folders — this composable takes [viewModel] directly
 * (not exploded into ~20 individual state/callback parameters, unlike the
 * rest of this file's usual "props in, callbacks out" convention) purely
 * because of how much this feature adds: Edit Mode, the open-folder modal,
 * and the Options popover each need several pieces of state and several
 * actions, and the resulting parameter list was worse for readability than
 * accepting the ViewModel directly. Root-level `onPreviewKeyEvent` here owns
 * exactly two new things Edit Mode needs that individual tiles can't own
 * themselves: direction-key interception (moving the active tile instead of
 * Compose's normal focus-search) and the Menu key (an alternate way to open
 * the Options popover, kept in case some remote actually sends it, though a
 * long-press already opens it too — see `AppTile`'s doc). This file also
 * tracks two small pieces of transient (non-ViewModel) coordinate state
 * purely so the Options popover can anchor itself next to whichever tile
 * opened it rather than appear as a centered modal — see the
 * `tileWindowPosition` comment below.
 */
@Composable
fun LauncherScreen(
    viewModel: LauncherViewModel,
    backdropLayer: GraphicsLayer,
    settingsFocusRequester: FocusRequester,
    onOpenAppSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onIdleChange: (Boolean) -> Unit = {},
    idleAllowed: Boolean = true,
) {
    val dockItems by viewModel.dockItems.collectAsStateWithLifecycle()
    // The system-settings tile opens PearTV's own settings screen instead of
    // launching Android's (user-directed swap with the status-pill gear).
    val handleAppClick: (TvApp, com.peartv.launcher.domain.repository.LaunchOrigin?) -> Unit =
        { app, origin ->
            if (app.packageName == SystemSettingsPackageName) onOpenAppSettings()
            else viewModel.onAppClick(app, origin)
        }
    val gridItems by viewModel.gridItems.collectAsStateWithLifecycle()
    val focusedApp by viewModel.focusedApp.collectAsStateWithLifecycle()
    val focusedItemId by viewModel.focusedItemId.collectAsStateWithLifecycle()
    val heroBackdrop by viewModel.heroBackdrop.collectAsStateWithLifecycle()
    val artworkSource by viewModel.artworkSource.collectAsStateWithLifecycle()
    val metadataRefreshToken by viewModel.metadataRefreshToken.collectAsStateWithLifecycle()
    val tier3Channels by viewModel.tier3Channels.collectAsStateWithLifecycle()
    val editMode by viewModel.editMode.collectAsStateWithLifecycle()
    val openFolder by viewModel.openFolder.collectAsStateWithLifecycle()
    val openFolderRenameMode by viewModel.openFolderRenameMode.collectAsStateWithLifecycle()
    val optionsMenu by viewModel.optionsMenu.collectAsStateWithLifecycle()
    val pendingMerge by viewModel.pendingMerge.collectAsStateWithLifecycle()
    val hasDismissedChannelsPrompt by viewModel.hasDismissedChannelsPrompt.collectAsStateWithLifecycle()
    val gridFolders = remember(gridItems) { gridItems.filterIsInstance<LauncherGridItem.FolderItem>() }

    // First-launch Channels permission prompt (Decisions Log) — only when
    // nothing else is already claiming focus/Back, so it never competes with
    // Edit Mode/the Options popover/an open folder (extremely unlikely to
    // overlap in practice, since this only ever shows once, near cold
    // launch, but defensive rather than assumed).
    val isChannelsPermissionGranted = rememberIsChannelsPermissionGranted()
    val showChannelsPrompt = !hasDismissedChannelsPrompt && !isChannelsPermissionGranted &&
        optionsMenu == null && openFolder == null && !editMode.isActive

    var lastDpadDirection by remember { mutableStateOf<DpadDirection?>(null) }

    // The folder tile's on-screen bounds at the moment it was opened, so the
    // modal can spring out of it and back into it (§ folder spring-open).
    var openingFolderBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }

    // The id of a folder tile that just finished its close animation, so
    // `AppGrid` can reclaim real focus on it — user-reported: without this,
    // closing a folder left focus wherever Compose's default fallback
    // happened to land, not back on the tile the folder actually opened
    // from. Set from `FolderScreen`'s own `onClosed` (below); cleared once
    // `AppGrid` reports the restore attempt made.
    var closedFolderFocusId by remember { mutableStateOf<String?>(null) }

    // `ContentCarousel`'s explicit `up` target for `TopShelfRow`'s tiles (see
    // that composable's own doc) — Compose's default geometric focus-search
    // failed to route DPAD_UP from a dock tile into the carousel at all,
    // confirmed on-device (one full-screen-sized target overlapping the same
    // hero `Box` the tray sits inside of, unlike the old per-poster
    // `ContentRows`).
    val carouselFocusRequester = remember { FocusRequester() }

    // Dock/grid column-aligned focus routing (user-reported: DPAD_UP from
    // the grid always landed on the dock's rightmost tile, not the column
    // actually above focus) — same "geometric search is unreliable" remedy
    // as `carouselFocusRequester` above, just at a different boundary. Both
    // lists are owned here, not by `TopShelfRow`/`AppGrid` individually,
    // since each composable needs the *other's* instances to point its own
    // `up`/`down` at (see each composable's own doc). `rowZeroCount` guards
    // against ever creating a `FocusRequester` that no tile will actually
    // attach to — a grid with fewer items than columns has empty slots in
    // its own row 0, and a `focusProperties` target that's never composed
    // throws when focus search actually tries to reach it.
    val dockApps = remember(dockItems) { dockItems.filterIsInstance<LauncherGridItem.AppItem>().map { it.app } }
    val dockFocusRequesters = remember(dockApps.size) { List(dockApps.size) { FocusRequester() } }

    // Options popover anchoring — real window (absolute screen) pixel
    // coordinates, which is exactly the coordinate space `Popup`'s own
    // `PopupPositionProvider` operates in (`OptionsMenu.kt`'s
    // `TileAnchoredPositionProvider`), so no manual conversion against this
    // file's own nested/padded local coordinate spaces is needed.
    var tileWindowPosition by remember { mutableStateOf<Offset?>(null) }
    var tileSize by remember { mutableStateOf(IntSize.Zero) }
    val onTilePositioned: (androidx.compose.ui.layout.LayoutCoordinates) -> Unit = { coordinates ->
        tileWindowPosition = coordinates.positionInWindow()
        tileSize = coordinates.size
    }

    val dockPackageNames = remember(dockItems) { dockItems.map { it.id }.toSet() }
    // Keyed on `focusedItemId`, not `focusedApp` — user-reported bug fix:
    // `onFolderFocused` (unlike `onAppFocused`) never touches `focusedApp`,
    // since a folder has no single `TvApp` to give the hero, so it kept
    // whatever app was last genuinely focused. Landing on a folder in the
    // grid after leaving the dock left that stale value pointing at a dock
    // app, which this check read as "still in the dock" and never
    // collapsed the hero — confirmed on-device this only ever happened
    // dock→folder, never dock→app, since `onAppFocused` always overwrites
    // it correctly. `focusedItemId` (`LauncherViewModel`'s own doc: "App or
    // Folder alike") updates for both, so it's the one this needs.
    // Defaults to expanded (true) before the first focus event lands on cold
    // launch — TopShelfRow's own FocusRequester fires almost immediately, so
    // this is only ever the state for a single initial frame.
    val isTopShelfFocused = focusedItemId == null || focusedItemId in dockPackageNames

    // What the hero shows follows the focused dock app and holds there while
    // focus is in the grid, so the artwork fading out, and the blurred ghost
    // left behind it for the grid, stay those of the app just viewed instead
    // of turning into the banner of whichever grid app is focused next.
    val liveHero = HeroSource(focusedApp, heroBackdrop, tier3Channels)
    val heldHero = remember { arrayOf(liveHero) }
    if (isTopShelfFocused) heldHero[0] = liveHero
    val hero = heldHero[0]

    val reduceMotion = LocalReduceMotion.current
    val animatedExpansion by animateFloatAsState(
        targetValue = if (isTopShelfFocused) 1f else 0f,
        animationSpec = if (reduceMotion) snap() else TvSprings.TopShelfExpansion,
        label = "heroExpansion",
    )
    val glassHost = LocalGlassArtworkHost.current
    val liquidGlass = isLiquidGlass()
    // A retargeted spring can carry velocity slightly past either end, and
    // every consumer below treats this as an alpha or an interpolation factor.
    val expansionProgress = animatedExpansion.coerceIn(0f, 1f)
    SideEffect { glassHost?.heroResting = expansionProgress > HeroRestingProgress }

    // Top Shelf idle: with channel art on screen and no input for a while, the
    // dock and the grid peek slide off the bottom edge and leave the artwork
    // full screen. The next key press only brings them back.
    var interactionCount by remember { mutableStateOf(0) }
    var isIdle by remember { mutableStateOf(false) }
    var swallowedKey by remember { mutableStateOf<Key?>(null) }

    // The artwork pan runs at its full rate around input and may step down, or
    // stop, after a long quiet spell.
    val tuning = LocalRenderTuning.current
    val panRate = remember { mutableIntStateOf(tuning.panFps) }
    LaunchedEffect(tuning) {
        snapshotFlow { interactionCount }.collectLatest {
            panRate.intValue = tuning.panFps
            delay(tuning.idleAfterSeconds * 1000L)
            panRate.intValue = tuning.idlePanFps
            if (tuning.suspendAfterSeconds > 0) {
                delay((tuning.suspendAfterSeconds - tuning.idleAfterSeconds).coerceAtLeast(0) * 1000L)
                panRate.intValue = 0
            }
        }
    }
    // Returning to the foreground counts as input, so the dock is always in
    // place after another app closes.
    LifecycleResumeEffect(Unit) {
        interactionCount++
        onPauseOrDispose {}
    }
    val canIdle = idleAllowed && isTopShelfFocused && tier3Channels.isNotEmpty() && optionsMenu == null &&
        openFolder == null && !editMode.isActive && pendingMerge == null && !showChannelsPrompt
    LaunchedEffect(canIdle, focusedItemId) {
        // Collected as a flow so that counting key presses recomposes nothing.
        snapshotFlow { interactionCount }.collectLatest {
            isIdle = false
            if (canIdle) {
                delay(TopShelfIdleMillis)
                isIdle = true
            }
        }
    }
    LaunchedEffect(isIdle) { onIdleChange(isIdle) }
    val idleProgress by animateFloatAsState(
        targetValue = if (isIdle) 1f else 0f,
        animationSpec = if (reduceMotion) snap() else TvSprings.TopShelfExpansion,
        label = "topShelfIdle",
    )

    // Folder-close is NOT handled here anymore — `FolderScreen` owns its own
    // `PredictiveBackHandler` so Back can animate the modal back into its
    // tile (Decisions Log: "Folder spring-open"). It registers deeper in the
    // tree, so it would shadow this branch anyway; keeping `openFolder` out
    // of the condition makes the split explicit. An Options popover / merge
    // prompt opened *on top of* an open folder still routes here — those
    // disable `FolderScreen`'s handler via its own `backEnabled`.
    // Declared first so that every more specific handler takes precedence:
    // Back at the root of the home screen rests it instead of leaving it.
    BackHandler { viewModel.requestHome() }

    BackHandler(enabled = optionsMenu != null || editMode.isActive || showChannelsPrompt) {
        when {
            optionsMenu != null -> viewModel.closeOptionsMenu()
            editMode.isActive -> viewModel.exitEditMode()
            showChannelsPrompt -> viewModel.dismissChannelsPrompt()
        }
    }

    Box(
        // No top inset reserved for StatusBar here anymore (user-directed:
        // the hero/tray region should reach the true top edge of the
        // screen, not be pushed down/clipped to avoid the clock/settings
        // pill). StatusBar is a separate overlay (MainActivity), drawn
        // after this content in the same Box, so it already floats visually
        // on top with no z-order changes needed — the earlier inset was
        // purely to stop the *collapsed* tray (which can reach flush with
        // the top edge) from visually colliding with the pill; that
        // trade-off is intentionally accepted now in favor of an unclipped
        // hero.
        modifier = modifier
            .fillMaxSize(),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            // Captured into a plain local — `maxHeight` is a
            // `BoxWithConstraintsScope` receiver property, out of reach via
            // an implicit receiver from as deep as the grid/tray offset
            // modifiers below sit (nested inside `CompositionLocalProvider`
            // and two more `Box`es, each introducing their own `BoxScope`
            // receiver first) — a plain captured local has no such limit.
            val screenHeight = maxHeight

            // User-directed: dock and grid tiles are one uniform grid — same
            // size, same spacing, throughout. Width-first now (PRODUCT_SPEC.md
            // §3.1: "sized to fit 5–6 columns... per the actual measured
            // screen width", and the real tvOS grid reference,
            // `design/IMG_1858.jpeg`, which shows one uniform tile size and
            // equal spacing in both directions across every row, its own
            // "recently used" top row included) — [collapsedGridColumns]
            // tiles fit exactly across the available width, tile height
            // follows from the fixed 5:3 [TileAspectRatio]. A prior
            // height-first version of this (divide screen height into 4
            // equal rows, derive width from that) ignored the screen's
            // actual width entirely — confirmed on-device as dock tiles
            // sized ~50% too wide, overflowing past the tray's own
            // container on a 16:9 screen.
            val collapsedGridColumns = 6
            val collapsedGridRows = 3
            val totalRows = collapsedGridRows + 1
            val availableForColumns = maxWidth - ScreenSafeAreaHorizontal * 2
            val collapsedTileWidth = (availableForColumns - TileSpacing * (collapsedGridColumns - 1)) / collapsedGridColumns
            val collapsedTileHeight = collapsedTileWidth / TileAspectRatio
            // Tile + its reserved §1.4 focus-label space — only real for
            // grid rows (the dock shows no label), but every row still
            // budgets for it here so the underlying grid math treats all 4
            // rows the same; the dock's own panel just doesn't use the full
            // slot it's given, its own doc (below) explains why.
            val collapsedRowSlotHeight = collapsedTileHeight + FocusLabelSpacing + FocusLabelHeight
            // User-directed: any vertical space left over once all 4 rows
            // are sized correctly by width gets redistributed evenly across
            // the gaps between them, so the whole block still spans the
            // full vertical safe area edge-to-edge instead of leaving one
            // dead gap at the bottom. Horizontal spacing (dock tile gaps,
            // grid column gaps) is untouched — it's load-bearing for the
            // exact 6-column fit above; only this vertical rhythm flexes.
            // Floored at [MinRowSpacing] so a screen tighter than expected
            // degrades to the old fixed gap instead of going negative.
            val availableForRows = screenHeight - ScreenSafeAreaVertical * 2
            val rowGapCount = totalRows - 1
            val effectiveRowSpacing = if (rowGapCount > 0) {
                ((availableForRows - collapsedRowSlotHeight * totalRows) / rowGapCount).coerceAtLeast(MinRowSpacing)
            } else {
                MinRowSpacing
            }
            // The dock's own real container height at this tile size —
            // equal [TrayPaddingVertical] padding on every side (this
            // composable's own tray-positioning doc), not the full
            // [collapsedRowSlotHeight] slot every row's math above assumes —
            // replaces the old, static `TopShelfTrayHeight` constant
            // everywhere below.
            val trayHeight = collapsedTileHeight + TrayPaddingVertical * 2
            // `trayHeight`, not `ScreenSafeAreaVertical + trayHeight` —
            // `AppGrid`'s own top `contentPadding` already adds
            // [ScreenSafeAreaVertical] again before its first row of tiles
            // actually renders, so including it here too would stack into
            // a larger gap after the dock instead of the same
            // [effectiveRowSpacing] every other row transition now uses.
            // This still starts the dock itself [ScreenSafeAreaVertical]
            // from the true top (that offset is applied at the tray's own
            // call site, below) — only the *grid's* box position accounts
            // for its own padding canceling out here.
            val gridCollapsedTop = trayHeight + effectiveRowSpacing
            val collapsedGridHeight = screenHeight - gridCollapsedTop

            val columnCount = columnCount(maxWidth, collapsedTileWidth)
            // Only ever as many as the grid's own row 0 actually has tiles
            // for (see the `dockFocusRequesters` doc above) — a grid with
            // fewer items than columns can't fill a whole row 0.
            val rowZeroCount = minOf(columnCount, gridItems.size)
            val gridRowZeroFocusRequesters = remember(rowZeroCount) { List(rowZeroCount) { FocusRequester() } }
            // Don't reserve the full [collapsedGridRows]-row height when
            // there isn't enough content to need it — confirmed on-device
            // this read as dead space below the actual last row, not
            // "filling the screen." Caps at [collapsedGridRows]; scrolls
            // (unchanged `AppGrid` behavior) for anything beyond that.
            val actualGridRows = if (columnCount > 0) {
                ((gridItems.size + columnCount - 1) / columnCount).coerceIn(1, collapsedGridRows)
            } else {
                collapsedGridRows
            }
            val actualGridHeight = (
                ScreenSafeAreaVertical * 2 +
                    collapsedRowSlotHeight * actualGridRows +
                    effectiveRowSpacing * (actualGridRows - 1).coerceAtLeast(0)
                ).coerceAtMost(collapsedGridHeight)

            // Tray's own expanded-position endpoint — see the hero Box's
            // own doc below. The grid (Layer 3) now shares this same
            // constant for its own expanded-state resting spot, so a sliver
            // of row 0 peeks up from the bottom edge even at full
            // expansion, matching the real tvOS reference.
            val expandedHeroHeight = maxHeight - HeroGridPeekHeight

            val gridState = rememberLazyGridState()
            var folderRender by remember { mutableStateOf<LauncherGridItem.FolderItem?>(null) }
            val currentDockFocusRequesters by rememberUpdatedState(dockFocusRequesters)
            LaunchedEffect(viewModel) {
                viewModel.homeRequests.collect {
                    // A folder is dropped without its collapse animation, which
                    // would otherwise reclaim focus for the folder's own tile.
                    folderRender = null
                    openingFolderBounds = null
                    closedFolderFocusId = null
                    interactionCount++
                    gridState.scrollToItem(0)
                    // One frame for a closing popup to release window focus.
                    withFrameNanos {}
                    runCatching { currentDockFocusRequesters.firstOrNull()?.requestFocus() }
                }
            }

    CompositionLocalProvider(
        LocalLastDpadDirection provides lastDpadDirection,
        LocalPanRate provides panRate,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .ambientBackground()
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyUp && event.key == swallowedKey) {
                        swallowedKey = null
                        return@onPreviewKeyEvent true
                    }
                    if (event.type == KeyEventType.KeyDown) {
                        interactionCount++
                        val wakes = directionFromKey(event.key) != null ||
                            event.key == Key.DirectionCenter || event.key == Key.Enter
                        if (isIdle && wakes) {
                            isIdle = false
                            swallowedKey = event.key
                            return@onPreviewKeyEvent true
                        }
                    }
                    if (event.type == KeyEventType.KeyDown) {
                        directionFromKey(event.key)?.let { lastDpadDirection = it }
                    }
                    // Edit Mode's direction-key interception must yield the
                    // instant an overlay (the popover, a folder, or the
                    // merge-confirm prompt) is on top — confirmed on-device
                    // that leaving this on unconditionally (whenever
                    // `editMode.isActive`) hijacked every arrow press for
                    // repositioning the *background* tile instead of letting
                    // the overlay's own rows/buttons navigate.
                    val editModeOwnsDirectionKeys = editMode.isActive && optionsMenu == null && openFolder == null && pendingMerge == null
                    when {
                        editModeOwnsDirectionKeys && directionFromKey(event.key) != null -> {
                            if (event.type == KeyEventType.KeyDown) {
                                directionFromKey(event.key)?.let { direction ->
                                    // Grid Reordering §8 (drag-to-merge) — a
                                    // tap (repeatCount 0, the OS's own signal
                                    // for "not held yet") always repositions,
                                    // exactly as before; only once the OS
                                    // starts auto-repeating the same held key
                                    // does continuing to aim at whatever's now
                                    // adjacent raise the merge-confirm prompt
                                    // instead of swapping through it — see
                                    // `LauncherViewModel.requestMerge`'s own
                                    // doc for why this split exists (a D-pad
                                    // press has no continuous hover state to
                                    // hang tvOS's own hold-to-merge gesture
                                    // on the way a touch-drag does).
                                    if (event.nativeKeyEvent.repeatCount == 0) {
                                        viewModel.moveActive(direction, columnCount)
                                    } else {
                                        viewModel.requestMerge()
                                    }
                                }
                            }
                            true
                        }
                        // Alternate path into the Options popover, in case some
                        // remote actually sends KEYCODE_MENU (this one, confirmed
                        // on-device, doesn't) — a long-press already opens it too.
                        optionsMenu == null && event.key == Key.Menu && event.type == KeyEventType.KeyDown -> {
                            viewModel.openOptionsMenu()
                            true
                        }
                        else -> false
                    }
                },
        ) {
            // Collapsing-header behavior (Decisions Log: "Hero/tray collapse-
            // on-grid-focus"), reworked from a height-animating hero Box +
            // Column reflow into three independently-offset layers sharing
            // one Box — user-directed: the previous version's hero Box
            // shrank only down to `expandedHeroHeight` (= maxHeight minus
            // [HeroGridPeekHeight]), always leaving a thin sliver of grid
            // visible even at full expansion, and that sliver's own
            // `ambientBackground`-lit tone read as a hard seam against
            // hero's own vignette fading to a flat tone right above it —
            // confirmed on-device, survived even after fading the vignette
            // toward `ambientPanelTint()` instead of flat background (still
            // two independently-animated regions meeting at a boundary).
            // Hero's backdrop art now always fills the full screen (fading
            // its own opacity via [expansionProgress] as `contentAlpha`,
            // already wired for this) instead of shrinking away — no more
            // boundary for a *hero* seam to form at. Tray and grid each
            // animate their own Y offset directly instead of relying on
            // Column reflow (grid) / [Alignment.BottomCenter] of a resizing
            // parent (tray) to reposition them as hero's height changed.
            //
            // Real-tvOS-reference comparison: the grid (Layer 3, below) once
            // again stops [HeroGridPeekHeight] short of the bottom edge at
            // full expansion instead of animating all the way off-screen —
            // matching the reference, which always shows a sliver of the
            // next row peeking up. This isn't the same hazard the paragraph
            // above describes: that old seam was a *flatly-lit* grid tone
            // butting straight up against the hero's own fade with nothing
            // bridging them. Here, [HeroGridPeekHeight] (47dp) sits entirely
            // inside the hero's own bottom vignette zone (`VignetteBottomFraction`,
            // Vignette.kt — ~22% of the screen height, far taller than the
            // peek), which already fades toward the same `ambientPanelTint()`
            // tone the grid's own backdrop uses — so the peeking tiles land
            // on an already-blended background, not a hard-lit one. Layer 2
            // (`GridBackdrop`, just below) deliberately stays gated on
            // `expansionProgress < 1f` regardless — it exists to bridge the
            // *collapsing* transition, and at rest (`expansionProgress == 1`)
            // the hero's own vignette alone already covers this.
            //
            // Deliberately NOT blocking background focus with
            // `focusProperties { canFocus = false }` while an overlay is
            // open, despite the theoretical risk of D-pad focus-search
            // reaching an obscured tile behind it: confirmed on a real
            // device that toggling a subtree's focusability in the same
            // recomposition pass where `OptionsMenu`/`FolderScreen`
            // request focus on themselves crashes with "ActiveParent with
            // no focused child" — a real Compose focus-system ordering
            // hazard, not something worth fighting for a polish item this
            // minor. The overlay's own initial `requestFocus()` already
            // wins focus in practice.
            Box(
                modifier = Modifier.fillMaxSize(),
            ) {
                val primaryChannel = hero.channels.firstOrNull()

                val restingTrayOffsetY = lerp(ScreenSafeAreaVertical, expandedHeroHeight - trayHeight, expansionProgress)
                // Far enough to carry the dock and its shadow past the bottom edge.
                val trayOffsetY = lerp(restingTrayOffsetY, screenHeight + TrayShadowElevation, idleProgress.coerceIn(0f, 1f))
                // How far above hero's own (now-static) bottom edge the
                // tray currently sits — passed down so the hero/carousel's
                // own title text can clear it correctly at every point in
                // the animation, not just at the two endpoints. See
                // `HeroBanner`'s `trayClearance` param doc.
                val trayClearance = (screenHeight - trayOffsetY).coerceAtLeast(ScreenSafeAreaVertical)

                // Layer 1 (bottom): hero backdrop, always full-screen — see
                // this Box's own doc above for why this no longer animates
                // its own height. Composed for as long as any of its own
                // fade-out is still visible ([expansionProgress] > 0), not
                // gated on the discrete [isTopShelfFocused] boolean — that
                // flips the instant focus leaves the tray, which previously
                // unmounted this composable on the very same frame, before
                // its own `contentAlpha` fade (already wired below) ever
                // got to animate — confirmed on-device as a hard cut, not a
                // fade, despite `contentAlpha` being correctly threaded
                // through this whole time.
                // [BackdropCapture] records this layer's rendered output into
                // [backdropLayer] every frame, so the tray and status pill
                // (later siblings / a `MainActivity`-level sibling) can each
                // redraw a live blurred crop of it via `Modifier.backdropBlur`.
                BackdropCapture(
                    layer = backdropLayer,
                    // Only record while the hero is essentially fully
                    // expanded — the moment it starts collapsing its own
                    // content is already fading toward transparent, so the
                    // layer freezes on the last *full-opacity* frame, which
                    // is what the collapsed dock/grid backdrops blur.
                    // A surface punches a hole in whatever it is drawn into, which
                    // must be the window itself rather than a captured layer.
                    // Clear glass also records the hero on its way back in:
                    // it has to bend the picture throughout the move, not only
                    // once the hero has settled.
                    capturing = (
                        expansionProgress > HeroRestingProgress ||
                            (liquidGlass && isTopShelfFocused && expansionProgress > 0f)
                        ) && glassHost?.surfaceActive != true,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (expansionProgress > 0f) {
                        if (primaryChannel != null) {
                            // Rapid dock navigation can swap `primaryChannel`
                            // several times within one poster's hold window.
                            // `key()` forces a full dispose/recompose of the
                            // carousel on each channel change instead of
                            // relying on its internal `remember(channel)` to
                            // reset in place — the latter left the auto-scroll
                            // timer permanently orphaned after fast channel
                            // churn (user-reported: "auto-scrolling stopped").
                            androidx.compose.runtime.key(primaryChannel) {
                                ContentCarousel(
                                    channel = primaryChannel,
                                    onProgramClick = viewModel::onProgramClick,
                                    resolveArtwork = viewModel::resolveArtwork,
                                    artworkSource = artworkSource,
                                    metadataRefreshToken = metadataRefreshToken,
                                    activeApp = hero.app,
                                    initialIndex = viewModel.carouselIndex(hero.app?.packageName),
                                    onIndexChange = { viewModel.setCarouselIndex(hero.app?.packageName, it) },
                                    focusRequester = carouselFocusRequester,
                                    upFocusRequester = settingsFocusRequester,
                                    trayClearance = trayClearance,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .alpha(expansionProgress),
                                )
                            }
                        } else {
                            HeroBanner(
                                activeApp = hero.app,
                                heroBackdrop = hero.backdrop,
                                contentAlpha = expansionProgress,
                                trayClearance = trayClearance,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }

                // Layer 2 (bottom-middle): the app grid's own background —
                // deliberately full-screen here, not sized/positioned to the
                // grid's own sub-box below (Layer 3, next) — confirmed
                // on-device that scoping it to just that box left the strip
                // above the tray and the empty margin either side of it
                // (`TrayOuterMargin`, `TopShelfRow`'s own doc) showing flat,
                // un-tinted [ambientBackground] instead, a hard seam right at
                // the tray's own edges, not just its bottom. Fades in as the
                // hero (Layer 1) fades out — `1f - expansionProgress`, the
                // exact mirror of Layer 1's own `expansionProgress` alpha —
                // so the two cross-dissolve into each other rather than one
                // snapping in where the other leaves off.
                if (expansionProgress < 1f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(1f - expansionProgress),
                    ) {
                        GridBackdrop(
                            backdropLayer = backdropLayer,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }

                // Layer 3 (middle): grid, slides up from just [HeroGridPeekHeight]
                // short of the bottom edge (expanded, [expansionProgress] = 1,
                // matching the real tvOS reference's peeking next-row sliver)
                // into its resting position right below where the tray sits
                // when collapsed ([expansionProgress] = 0) — same resting
                // position/height the old `Modifier.weight(AppGridWeight)`
                // inside a Column gave it, just computed directly now that
                // this isn't a Column anymore.
                if (gridItems.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(actualGridHeight)
                            .offset(
                                y = lerp(screenHeight - HeroGridPeekHeight, gridCollapsedTop, 1f - expansionProgress) +
                                    HeroGridPeekHeight * idleProgress.coerceIn(0f, 1f),
                            ),
                    ) {
                        AppGrid(
                            items = gridItems,
                            onAppClick = handleAppClick,
                            onFolderClick = { id, rect ->
                                openingFolderBounds = rect
                                viewModel.openFolder(id)
                            },
                            onAppFocused = viewModel::onAppFocused,
                            onFolderFocused = viewModel::onFolderFocused,
                            editMode = editMode,
                            optionsMenuTargetId = optionsMenu?.targetId,
                            onOpenOptionsMenu = viewModel::openOptionsMenu,
                            onTilePositioned = onTilePositioned,
                            columnCount = columnCount,
                            upFocusRequesters = dockFocusRequesters,
                            rowZeroFocusRequesters = gridRowZeroFocusRequesters,
                            tileWidth = collapsedTileWidth,
                            rowSpacing = effectiveRowSpacing,
                            state = gridState,
                            restoreFocusId = closedFolderFocusId,
                            onRestoreFocusHandled = { closedFolderFocusId = null },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }

                // Layer 4 (top): tray — always fully opaque/visible, drawn
                // last so grid tiles sliding up under it (previous layer)
                // never cover it mid-transition. Collapsed position is
                // [ScreenSafeAreaVertical] from the top, the same margin the
                // grid's own contentPadding uses; expanded position is the
                // same [Alignment.BottomCenter]-of-hero spot the old height-
                // animating hero Box used to produce.
                if (dockItems.isNotEmpty()) {
                    TopShelfRow(
                        apps = dockApps,
                        onAppClick = handleAppClick,
                        backdropLayer = backdropLayer,
                        // Light blur over the live hero when expanded; heavy
                        // over the frozen still once collapsed (user-directed).
                        blurRadius = lerp(collapsedBlurRadius(), DockBlurRadius, expansionProgress),
                        // User-directed: Up from a dock tile should always
                        // reach something — the carousel when this app has
                        // one, straight to Settings otherwise (there's no
                        // "top shelf content" to stop at for a Tier 1/2 app).
                        upFocusRequester = if (primaryChannel != null) carouselFocusRequester else settingsFocusRequester,
                        focusRequesters = dockFocusRequesters,
                        downFocusRequesters = gridRowZeroFocusRequesters,
                        onAppFocused = viewModel::onAppFocused,
                        editMode = editMode,
                        optionsMenuTargetId = optionsMenu?.targetId,
                        onOpenOptionsMenu = viewModel::openOptionsMenu,
                        onTilePositioned = onTilePositioned,
                        tileWidth = collapsedTileWidth,
                        restoreFocusId = focusedItemId,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .offset(y = trayOffsetY),
                    )
                }
            }

            if (editMode.isActive && pendingMerge == null) {
                EditModeHint(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 16.dp),
                )
            }

            // Kept composed through the close animation: [openFolder] goes
            // null the instant Back is pressed, but the modal still has to
            // animate back into its tile — `folderRender` holds the folder
            // until `FolderScreen` reports its exit animation finished.
            LaunchedEffect(openFolder) {
                if (openFolder != null) folderRender = openFolder
            }
            val folderRenderValue = folderRender
            if (folderRenderValue != null) {
                FolderScreen(
                    folder = folderRenderValue,
                    originBounds = openingFolderBounds,
                    tileWidth = collapsedTileWidth,
                    expanded = openFolder != null,
                    backEnabled = openFolder != null && optionsMenu == null && pendingMerge == null,
                    onBack = viewModel::closeFolder,
                    onClosed = {
                        closedFolderFocusId = folderRenderValue.id
                        folderRender = null
                        openingFolderBounds = null
                    },
                    enterRenameMode = openFolderRenameMode,
                    onRename = { viewModel.renameFolder(folderRenderValue.id, it) },
                    onAppClick = handleAppClick,
                    onAppFocused = viewModel::onAppFocused,
                    optionsMenuTargetId = optionsMenu?.targetId,
                    onOpenOptionsMenu = viewModel::openOptionsMenu,
                    onTilePositioned = onTilePositioned,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            val pendingMergeValue = pendingMerge
            if (pendingMergeValue != null) {
                MergeConfirmPrompt(
                    activeLabel = pendingMergeValue.activeLabel,
                    targetLabel = pendingMergeValue.targetLabel,
                    onConfirm = viewModel::confirmMerge,
                    onCancel = viewModel::cancelMerge,
                )
            }

            val optionsMenuValue = optionsMenu
            if (optionsMenuValue != null) {
                val targetId = optionsMenuValue.targetId
                val isInsideFolder = remember(targetId, gridFolders) {
                    gridFolders.any { folder -> folder.apps.any { it.packageName == targetId } }
                }
                val isFolderTarget = remember(targetId, gridFolders) { gridFolders.any { it.id == targetId } }
                val tileBoundsInWindow = remember(tileWindowPosition, tileSize) {
                    val position = tileWindowPosition ?: Offset.Zero
                    androidx.compose.ui.unit.IntRect(
                        left = position.x.roundToInt(),
                        top = position.y.roundToInt(),
                        right = (position.x + tileSize.width).roundToInt(),
                        bottom = (position.y + tileSize.height).roundToInt(),
                    )
                }
                OptionsMenu(
                    isInsideFolder = isInsideFolder,
                    isFolderTarget = isFolderTarget,
                    folders = gridFolders,
                    tileBoundsInWindow = tileBoundsInWindow,
                    onEditHomeScreen = viewModel::startEditHomeScreen,
                    onMoveToFolder = viewModel::optionsMoveToFolder,
                    onNewFolder = viewModel::optionsNewFolder,
                    onEjectFromFolder = viewModel::optionsEjectFromFolder,
                    onDeleteApp = viewModel::optionsDeleteApp,
                    onDismiss = viewModel::closeOptionsMenu,
                    backdropLayer = backdropLayer,
                )
            }

            if (showChannelsPrompt) {
                ChannelsPermissionPrompt(onDismiss = viewModel::dismissChannelsPrompt)
            }
        }
    }
    }
    }
}

/** Mirrors `GridCells.FixedSize(tileWidth)`'s own column-count math (floor of available/cell width) — `AppGrid`'s real layout, not a guess, so Edit Mode's row-based Up/Down movement lines up with what's actually on screen. [tileWidth] defaults to the shared tray/grid constant, but the collapsed grid's own larger, screen-height-derived size (`LauncherScreen`'s own doc on that) must be passed here explicitly once it diverges from that default — this is real column math, not cosmetic, and Edit Mode's movement breaks silently if it drifts from whatever `AppGrid` is actually laying out. */
private fun columnCount(maxWidth: androidx.compose.ui.unit.Dp, tileWidth: androidx.compose.ui.unit.Dp = TileWidth): Int {
    val available = maxWidth - ScreenSafeAreaHorizontal * 2
    return ((available + TileSpacing) / (tileWidth + TileSpacing)).toInt().coerceAtLeast(1)
}

/** Expansion beyond which the hero counts as at rest: it is captured, and panels may use its cached blur. */
private const val HeroRestingProgress = 0.98f

/** Input-free time on a dock tile with channel art before the dock slides away. */
private const val TopShelfIdleMillis = 10_000L

/** The app, backdrop and channels the hero is drawn from. */
private class HeroSource(
    val app: TvApp?,
    val backdrop: TmdbBackdrop?,
    val channels: List<AppChannel>,
)
