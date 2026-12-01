package com.peartv.launcher.ui.launcher

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * PRODUCT_SPEC.md §3.1.1 Decisions Log: tiles originally standardized on
 * 16:9, matching the native 320x180 leanback banner (§2.2) — not the
 * `peartv` web reference's ~1.54:1 ratio. Corner radius / gap proportions
 * carry over. User-directed follow-up: adjusted to 5:3, closer to the real
 * tvOS reference (`design/IMG_1858.jpeg`) than the native banner ratio.
 *
 * One shared width for BOTH the top shelf and the grid — confirmed against
 * the actual `peartv` reference: `.tile-row-glass` uses the exact same
 * `grid-auto-columns: 200px` as `.tile-remaining`'s grid. The tray is only
 * visually distinct via its glass-panel container (see TopShelfRow), never
 * via a bigger tile — an earlier pass here made top-shelf tiles larger
 * (288x162dp vs 224x126dp), which was wrong.
 *
 * `AppGrid` uses `GridCells.FixedSize(TileWidth)`, not `Fixed(N)`/`Adaptive`
 * (both of which stretch cells to fill available space — confirmed
 * on-device that `Fixed(5)` silently overrode any width a tile requested).
 * `FixedSize` is Compose Foundation's actual equivalent of the reference's
 * `repeat(auto-fill, 200px)`: fixed cell size, computed column count, no
 * stretch — which is also what makes tray/grid tiles guaranteed identical,
 * since both now reference this same literal constant.
 *
 * 130dp is Apple's six-column tvOS grid at two points per dp: 260pt tiles,
 * 40pt gaps and 80pt side margins on a 1920x1080 canvas, so six tiles fill
 * this device's 960dp logical width without horizontal scroll.
 */
val TileWidth = 130.dp
const val TileAspectRatio = 5f / 3f
val TileHeight: Dp = TileWidth / TileAspectRatio
val TileCornerRadius = 12.dp
val TileSpacing = 20.dp

/** The least vertical gap between home screen rows; four rows of tiles and labels share a 540dp screen. */
val MinRowSpacing = 12.dp

/**
 * PRODUCT_SPEC.md §1.4 per-tile focus label — reserved *permanently*
 * (occupied whether or not the tile is currently focused, only the label's
 * own alpha changes) rather than only while visible, per that section's own
 * resolution of its "unresolved detail": reserving the space avoids every
 * neighboring row/tile reflowing on each focus change, which a
 * conditionally-present label would cause.
 */
// User-directed: more breathing room between the tile and its label than
// the original 4.dp — bumped to 8.dp, then to 12.dp after that still read
// too tight against the tile's own bottom edge (on-device, Shield).
val FocusLabelSpacing = 12.dp
val FocusLabelHeight = 20.dp

/** Tile + its reserved label space — the actual per-item height grid rows need to account for (§1.4). Tray tiles don't reserve this — see `TopShelfTrayHeight`. */
val TopShelfItemHeight: Dp = TileHeight + FocusLabelSpacing + FocusLabelHeight

/** TV overscan-safe inset for the grid and hero text: tvOS's 80pt sides and 60pt top and bottom. */
val ScreenSafeAreaHorizontal = 40.dp
val ScreenSafeAreaVertical = 30.dp

/**
 * Top-shelf glass tray — PRODUCT_SPEC.md §3.1.1's `.tile-row-glass`
 * reference (`padding: 18px 28px`, `border-radius: 28px`, translated to
 * TV-appropriate dp values, not a literal px copy).
 *
 * Column-aligned with the grid below (tvOS photo reference,
 * `design/IMG_1858.jpeg` vs `IMG_1859.jpeg`): the tray's horizontal content
 * padding is [ScreenSafeAreaHorizontal] — the same inset the grid's
 * `contentPadding` uses — not a separate, narrower `TrayPaddingHorizontal`,
 * so column 0/1/2... line up vertically between the tray and every grid row
 * beneath it. An earlier version of this tray shrank to a "snug," content-
 * sized width when there were only a few pinned apps; that's gone — a
 * user-directed reversal (this file's tray/grid alignment is more important
 * than a tightly-hugging panel).
 *
 * [TrayOuterMargin] is a separate, later refinement (user-directed: "a
 * little bit narrower") — applied as an *outer* margin around the whole
 * panel (shadow/clip/background/border all sit inside it), not the tray's
 * inner content padding above, so the panel itself reads as a floating card
 * with breathing room from the screen edge rather than a full-bleed bar.
 */
val TrayPaddingVertical = 16.dp
/** Concentric with the tiles it holds: their corner radius plus the padding around them. */
val TrayCornerRadius = TileCornerRadius + TrayPaddingVertical

/** With the tray's inner padding this totals [ScreenSafeAreaHorizontal], keeping dock and grid columns aligned. */
val TrayOuterMargin = ScreenSafeAreaHorizontal - TrayPaddingVertical

/** Soft drop shadow under the glass tray so it reads as floating (user-directed) — subtle, and near-invisible on a dark background by nature. */
val TrayShadowElevation = 12.dp

/**
 * Tray/pill panel fill opacity over the live `RenderEffect` backdrop blur
 * (`BackdropBlur.kt`'s `glassTint`) — shared by `TopShelfRow` and `StatusBar`
 * so both panels read as one consistent translucent material. Split by theme
 * (see `glassTint`): a dark tint over a dark blur reads as glass at this
 * alpha, but a light tint at the same alpha washes the blur flat, so the
 * light-mode value is *lower*.
 */
const val TranslucentPanelAlpha = 0.42f
const val TranslucentPanelAlphaLight = 0.16f

/** Appearance > Transparency Effects, off — `glassTint()`'s fill when the live blur is skipped, matching that setting row's own description ("a more solid look") rather than either theme's translucent value above. */
const val SolidPanelAlpha = 0.96f

/**
 * The tray's full rendered height — tile height + the tray's own vertical
 * padding, deliberately *not* [TopShelfItemHeight] (tray tiles don't carry
 * the per-tile focus label — user-directed: the tray's own "you're focused
 * here" read already comes from the scale/glow motion, a label felt
 * redundant in that context specifically, unlike the grid).
 */
val TopShelfTrayHeight: Dp = TileHeight + TrayPaddingVertical * 2

/**
 * Hero/tray/grid collapsing-header behavior — tvOS photo reference
 * (`design/IMG_1858.jpeg` vs `IMG_1859.jpeg`): focused-in-tray shows a large
 * hero, tray sitting [HeroGridPeekHeight] above the very bottom edge;
 * focused-in-grid collapses the tray up to flush with the top, backdrop
 * artwork fading out entirely as it collapses (`LauncherScreen`'s
 * `heroExpansion` animation — these are its two endpoints, not a fixed
 * split).
 *
 * Originally sized to also keep a sliver of the grid's own first row
 * peeking out below hero at full expansion, then pulled back to a fully
 * off-screen grid at that endpoint after that peeking sliver caused a
 * confirmed-on-device background-seam bug against the *old* height-
 * animating-hero architecture (`LauncherScreen.kt`'s own doc has the full
 * history). Real-tvOS-reference comparison restored the peek: the current
 * architecture's hero vignette already fades to the same ambient tone the
 * grid sits on well before this peek amount is reached, so the old seam
 * hazard doesn't apply anymore (see `LauncherScreen.kt`'s own doc on its
 * grid `Box` for the reasoning) — this constant now drives both the tray's
 * breathing room from the bottom edge *and* the grid's peek amount in the
 * expanded state, deliberately shared rather than split into two similar-
 * but-different values.
 */
val HeroGridPeekHeight = ScreenSafeAreaVertical + 20.dp

/**
 * Grid Reordering & Folders §2 — long-press-to-enter-Edit-Mode threshold and
 * the jiggle oscillation's own timing/magnitude, taken directly from the
 * user's functional spec ("Holding down... for 1,000 ms," "±1.2° over a 120
 * ms sine loop").
 */
const val EditModeLongPressMillis = 1000L
const val JiggleRotationDegrees = 1.2f
const val JiggleLoopMillis = 120
const val JiggleNonActiveScale = 0.95f
const val JiggleActiveScale = 1.15f
const val JiggleDimmedAlpha = 0.7f

/** Options popover — dim-only treatment (no jiggle) for whichever tile the popover is currently open on, matching the design reference (`design/editHomeScreen.png`): the target tile darkens; Edit Mode/jiggle hasn't started yet at this point. */
const val OptionsMenuTargetDimAlpha = 0.5f

/**
 * §5 closed folder tile — frosted-glass background (API 30 fallback: flat
 * tint, matching the tray's own SDK-gated blur pattern) plus a mini
 * thumbnail matrix. User-directed against the real tvOS photo reference
 * (`design/IMG_1858.jpeg`): always a fixed [FolderTileGridColumns]×3 grid —
 * apps fill left to right, top to bottom, and a folder with fewer than
 * [FolderTileMaxThumbnails] (9 = 3×3) apps just leaves the remaining grid
 * slots empty rather than the grid shrinking to fit however many there are.
 * Each mini thumbnail keeps [TileAspectRatio] (5:3), the same as every
 * other tile in this app, rather than being cropped to a square.
 */
val FolderTileMatrixSpacing = 4.dp
const val FolderTileMaxThumbnails = 9
const val FolderTileGridColumns = 3
val FolderTitleSpacing = 8.dp

/** §5 open folder — sub-grid modal sizing; same tile metrics as the root grid, just presented inside a centered, dimmed-backdrop panel. */
val FolderModalWidth = 720.dp
val FolderModalPadding = 32.dp

/** Vertical breathing room inside the folder modal's own sub-grid — without it, a focused first-row tile's scale-up (AppTile's default 1.15x) clipped against the grid's own bounds (confirmed on-device). */
val FolderGridTopPadding = 12.dp
