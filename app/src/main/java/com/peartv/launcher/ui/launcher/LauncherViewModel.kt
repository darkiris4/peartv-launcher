package com.peartv.launcher.ui.launcher

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.peartv.launcher.domain.model.AppChannel
import com.peartv.launcher.domain.model.ArtworkMatch
import com.peartv.launcher.domain.model.ChannelProgram
import com.peartv.launcher.domain.model.GridNode
import com.peartv.launcher.domain.model.ResolvedArtwork
import com.peartv.launcher.domain.model.TmdbBackdrop
import com.peartv.launcher.domain.model.TvApp
import com.peartv.launcher.domain.model.renumbered
import com.peartv.launcher.domain.model.stableId
import com.peartv.launcher.domain.model.withDock
import com.peartv.launcher.domain.model.withPosition
import com.peartv.launcher.domain.repository.ArtworkSource
import com.peartv.launcher.domain.repository.ChannelsRepository
import com.peartv.launcher.domain.repository.LaunchOrigin
import com.peartv.launcher.domain.repository.LayoutRepository
import com.peartv.launcher.domain.repository.SettingsRepository
import com.peartv.launcher.domain.repository.TmdbRepository
import com.peartv.launcher.domain.repository.TvdbRepository
import com.peartv.launcher.domain.usecase.GetInstalledAppsUseCase
import com.peartv.launcher.domain.usecase.LaunchAppUseCase
import com.peartv.launcher.domain.usecase.LaunchContentUseCase
import com.peartv.launcher.domain.usecase.RequestUninstallUseCase
import com.peartv.launcher.ui.focus.DpadDirection
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Grid Reordering & Folders — the dock+grid rearrange state machine. `isActive`/`activeId` describe the one tile currently "picked up"; since D-pad direction presses are entirely consumed to move it (`LauncherScreen`'s root key handling), the active tile and Compose's own focused tile are the same thing for the whole edit session — there's no way to focus-navigate to a different tile without exiting first. Only ever entered via [LauncherViewModel.startEditHomeScreen] (the Options popover's "Edit Home Screen" row) — a long-press alone no longer enters it directly. */
data class EditModeState(
    val isActive: Boolean = false,
    val activeId: String? = null,
)

/** Grid Reordering & Folders §8 (drag-to-merge) — a held direction that landed on a mergeable neighbor, awaiting the user's confirm/cancel before [LauncherViewModel.confirmMerge] actually touches the layout. Identifies both apps by [targetPackageName]/[activeId], not by direction/position — captured before any swap the same held press triggers, so the two may no longer be spatially adjacent by confirm time (see [LauncherViewModel.moveActive]'s own doc). [activeLabel]/[targetLabel] are pre-resolved display names, not re-looked-up at render time, so `LauncherScreen`'s confirmation prompt doesn't need its own `TvApp` lookup path. */
data class PendingMerge(
    val activeId: String,
    val targetPackageName: String,
    val activeLabel: String,
    val targetLabel: String,
)

/** The small anchored "liquid glass" popover a long-press opens on whatever tile currently has focus — Edit Home Screen / Move to… / Delete App. */
data class OptionsMenuState(val targetId: String)

/** [LauncherViewModel.resolveArtwork]'s `Automatic` reactive floor — a 720p landscape backdrop reads acceptably full-bleed on real hardware; below this, channel art is treated as "low-res" and a provider match is preferred if one exists. No existing product research pins this exact number; a reasonable starting point, tune by eye if it proves too strict/lax on real channel data. */
private const val MinAcceptableArtWidth = 1280

/** See [MinAcceptableArtWidth]. */
private const val MinAcceptableArtHeight = 720

/** [LauncherViewModel.heroBackdrop]'s Tier 1 rotation interval — PRODUCT_SPEC.md §3.1.2 speced "every 5–10s"; picked the midpoint. */
private const val HeroBackdropRotationMillis = 7_000L

/**
 * Owns the launcher screen's UI state — the installed-app list (via
 * [GetInstalledAppsUseCase]) and, per this task's requirement, which app is
 * currently focused, so [HeroBanner] can react to it independently of
 * whichever row (top shelf or grid) actually holds focus right now.
 *
 * [focusedApp] is driven entirely by [onAppFocused], which every [AppTile]
 * calls the instant it gains focus (see `Modifier.tvOSFocusable`'s
 * `onFocusChange`) — there's deliberately no "nothing focused" state to
 * handle, since D-pad navigation always keeps exactly one item focused once
 * the initial cold-launch focus request (§1.3) lands.
 *
 * [heroBackdrop] is Tier 1 (§3.1.1/§2.4's three-tier model): non-null only
 * when the focused app is curated ([TvApp.tmdbProviderId] set, §3.2.1), a TMDB
 * API key is configured (§4's settings screen), *and* [ArtworkSource] isn't
 * [ArtworkSource.Native] — see that enum's own doc for why disabling this
 * unconditional-until-now lookup is a real behavior change, not a
 * preservation of what shipped before it existed. `null` otherwise, which
 * [HeroBanner] reads as "fall back to Tier 2" (its own local banner art).
 * Carries the trending title alongside the backdrop URL (§3.1.2's restored
 * hero title — the *content's* title, not the app's name; that stays §1.4's
 * per-tile label). `flatMapLatest` cancels any in-flight TMDB fetch the
 * instant focus (or the setting) moves again — necessary since rapid D-pad
 * traversal changes [focusedApp] far faster than a network round-trip
 * resolves, and a stale response landing after focus has already moved on
 * would otherwise flash the wrong app's backdrop.
 *
 * Grid Reordering & Folders — [layoutRepository] is reconciled against every
 * fresh [apps] emission (install/uninstall, and the very first cold launch)
 * so [dockItems]/[gridItems] are always resolved from the persisted,
 * user-editable [GridNode] layout rather than the old fixed alphabetical
 * sort. A long-press always opens the Options popover ([optionsMenu]) first;
 * Edit Mode ([editMode]) and the open folder modal ([openFolder]) are both
 * reached *from* that popover, not directly from the long-press itself
 * (user-directed revision — the original double-long-press design felt
 * clunky in practice). All three are owned here rather than as local
 * Composable state, since every action any of them expose
 * (move/rename/eject/delete) needs to read-modify-write the same persisted
 * layout.
 */
class LauncherViewModel(
    getInstalledApps: GetInstalledAppsUseCase,
    private val launchApp: LaunchAppUseCase,
    private val launchContent: LaunchContentUseCase,
    private val requestUninstall: RequestUninstallUseCase,
    private val settingsRepository: SettingsRepository,
    private val tmdbRepository: TmdbRepository,
    private val tvdbRepository: TvdbRepository,
    private val channelsRepository: ChannelsRepository,
    private val layoutRepository: LayoutRepository,
) : ViewModel() {

    val apps: StateFlow<List<TvApp>> = getInstalledApps()

    private val _focusedApp = MutableStateFlow<TvApp?>(null)
    val focusedApp: StateFlow<TvApp?> = _focusedApp.asStateFlow()

    /** Grid Reordering & Folders §2 — whatever tile currently has real D-pad focus, App or Folder alike (only [focusedApp] above needs the resolved [TvApp] specifically, for the hero). Long-press-to-enter-Edit-Mode (`LauncherScreen`'s root key handling) needs this regardless of which kind of tile it is. */
    private val _focusedItemId = MutableStateFlow<String?>(null)
    val focusedItemId: StateFlow<String?> = _focusedItemId.asStateFlow()

    /** Bumped by [refreshMetadata] — in-memory only, never persisted (a re-fetch request, not a preference). [heroBackdrop]'s `combine` below re-triggers its `flatMapLatest` on every bump, and `ContentCarousel`'s `resolvedBackdrops` cache keys on [metadataRefreshToken] alongside [artworkSource] (same invalidation reasoning as that field's own doc) — so Content Sources > "Refresh Metadata" actually re-queries TMDB/TVDB instead of reusing whatever this session already resolved. */
    private val _metadataRefreshToken = MutableStateFlow(0)

    /**
     * [heroBackdrop]'s rotation position, keyed by TMDB provider id — same
     * user-reported issue and same shape of fix as [carouselIndexByPackage]'s
     * own doc below: refocusing an app (even the exact same one) always
     * restarted this rotation at its first trending title, since `index`
     * lived only as a local `var` inside that flow's own `flatMapLatest`
     * branch — torn down and rebuilt from scratch on every focus change, by
     * design of `flatMapLatest` itself. Keyed by provider id rather than
     * package name since that's what actually determines the fetched list —
     * two apps sharing a provider id correctly share a rotation position too.
     */
    private val heroBackdropIndexByProvider = mutableMapOf<Int, Int>()

    /**
     * PRODUCT_SPEC.md §3.1.2 — Tier 1's backdrop rotates through up to a
     * handful of currently-popular titles for the focused app's provider,
     * one [HeroBackdropRotationMillis] hold apiece; `HeroBanner`'s existing
     * `Crossfade` on this value's `backdropUrl` is what actually renders the
     * transition, so no change was needed there. Plain `flow { }` + `delay`
     * inside `flatMapLatest`, not a separate ticker `combine`d in: this way
     * a focus/key/source change (the outer `flatMapLatest`) cancels an
     * in-flight rotation loop for free, same protection this section's own
     * doc already describes for the single-fetch case — a stale rotation
     * from the *previous* app can't keep emitting after focus has moved on.
     * A single-result list holds forever (no `delay`/re-emit) rather than
     * looping to re-emit the same value on a timer for no visible effect.
     */
    val heroBackdrop: StateFlow<TmdbBackdrop?> =
        combine(focusedApp, settingsRepository.tmdbApiKey, settingsRepository.artworkSource, _metadataRefreshToken) { app, apiKey, source, _ ->
            Triple(app, apiKey, source)
        }
            .flatMapLatest { (app, apiKey, source) ->
                val providerId = app?.tmdbProviderId
                if (source == ArtworkSource.Native || providerId == null || apiKey.isNullOrBlank()) {
                    flowOf(null)
                } else {
                    flow<TmdbBackdrop?> {
                        val backdrops = tmdbRepository.fetchTrendingBackdrops(providerId, apiKey)
                        if (backdrops.isEmpty()) {
                            emit(null)
                            return@flow
                        }
                        var index = (heroBackdropIndexByProvider[providerId] ?: 0) % backdrops.size
                        while (true) {
                            heroBackdropIndexByProvider[providerId] = index
                            emit(backdrops[index])
                            if (backdrops.size == 1) return@flow
                            delay(HeroBackdropRotationMillis)
                            index = (index + 1) % backdrops.size
                        }
                    }
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** `ContentCarousel` reads this directly (not just through [resolveArtwork]'s own internal read) so its `resolvedBackdrops` cache can key on the live value — a setting change needs to invalidate previously-resolved per-program decisions made under the old policy, not just affect newly-resolved ones. Defaults to [ArtworkSource.Native], same as [SettingsRepository]'s own default, so there's no flash of a different policy before the real persisted value loads. */
    val artworkSource: StateFlow<ArtworkSource> = settingsRepository.artworkSource
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ArtworkSource.Native)

    val metadataRefreshToken: StateFlow<Int> = _metadataRefreshToken.asStateFlow()

    /** Content Sources > "Refresh Metadata" — see [_metadataRefreshToken]'s own doc. */
    fun refreshMetadata() {
        _metadataRefreshToken.value++
    }

    /**
     * Tier 3 (§2.4/§3.1.1) — real Home Screen Channels data for the focused
     * app, independent of [heroBackdropUrl]'s Tier 1/2 logic. Highest display
     * priority whenever non-empty: [LauncherScreen] shows Content Rows instead
     * of [HeroBanner] for as long as this stays non-empty, per spec. Kept as
     * its own flow rather than folded into [heroBackdropUrl] so Tier 1's
     * already-verified logic stays untouched — the UI layer alone decides
     * which one wins.
     *
     * A `List`, not a single nullable [AppChannel]: a package can publish
     * more than one distinct channel (e.g. Plex's own "Continue Watching"
     * alongside a separate "Recently Released" channel —
     * `design/IMG_1859.jpeg`'s real tvOS reference shows exactly this side
     * by side), and [ChannelsRepository.fetchChannels] now surfaces all of
     * them rather than silently keeping only whichever one it found first.
     */
    val tier3Channels: StateFlow<List<AppChannel>> = focusedApp
        .flatMapLatest { app ->
            val packageName = app?.packageName
            if (packageName == null) {
                flowOf(emptyList())
            } else {
                flowOf(channelsRepository.fetchChannels(packageName))
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * `ContentCarousel`'s rotation position, keyed by package — user-reported:
     * defocusing a tile and refocusing it later always restarted the carousel
     * at its first program, which read as unnatural (a real channel doesn't
     * forget its place because you looked away). Root cause was that the
     * carousel's `index`/`phase`/`cycle` lived entirely in `remember(channel)`
     * inside `ContentCarousel` itself — composable-local state that's
     * discarded the instant the composable unmounts (which happens on every
     * defocus, since only the currently-focused app's carousel is composed at
     * all), regardless of whether [tier3Channels] happens to return an
     * `equals()`-identical `AppChannel` for the same package on refocus (it
     * doesn't; each focus re-fetches fresh). Hoisting just the position here
     * — not the phase/cycle/timer state, which are fine to restart fresh —
     * survives exactly as long as this ViewModel does (the whole launcher
     * session), which is the natural scope: not full persistence across app
     * restarts, just "don't forget where you were while the launcher is still
     * running." A plain mutable map, not a `StateFlow`: nothing should
     * recompose when this changes, it's read once at the carousel's own
     * mount time and written back as it plays.
     */
    private val carouselIndexByPackage = mutableMapOf<String, Int>()

    fun carouselIndex(packageName: String?): Int = packageName?.let { carouselIndexByPackage[it] } ?: 0

    fun setCarouselIndex(packageName: String?, index: Int) {
        if (packageName != null) carouselIndexByPackage[packageName] = index
    }

    private val appsByPackage: StateFlow<Map<String, TvApp>> = apps
        .map { list -> list.associateBy { it.packageName } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    /**
     * First-launch Channels permission prompt (Decisions Log) — seeded
     * `true` (hidden), not `false`, so a *returning* user who already
     * dismissed it never sees a one-frame flash of the prompt while
     * DataStore's real (async) value is still loading; a genuinely
     * first-time user just sees it appear slightly after the rest of the
     * UI rather than flicker. `ContentCarousel`/`ChannelsRepository` degrade
     * silently without `READ_TV_LISTINGS` (§2.4) — nothing else in the app
     * would otherwise tell a user this capability exists at all.
     */
    val hasDismissedChannelsPrompt: StateFlow<Boolean> = settingsRepository.hasDismissedChannelsPrompt
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    fun dismissChannelsPrompt() {
        viewModelScope.launch { settingsRepository.setChannelsPromptDismissed() }
    }

    /** Grid Reordering & Folders Decisions Log "Seed precedence"/"New app placement" — reconciled every time the installed-app set changes, not just once at cold launch. */
    init {
        apps.onEach { list -> if (list.isNotEmpty()) layoutRepository.reconcile(list) }
            .launchIn(viewModelScope)
    }

    val layout: StateFlow<List<GridNode>> = layoutRepository.layout
        .map { it.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private data class ResolvedLayout(val dock: List<LauncherGridItem>, val grid: List<LauncherGridItem>)

    private val resolvedLayout: StateFlow<ResolvedLayout> =
        combine(layout, appsByPackage) { nodes, byPackage ->
            val dock = nodes.filter { it.isDock }.sortedBy { it.position }.mapNotNull { it.toGridItem(byPackage) }
            val grid = nodes.filterNot { it.isDock }.sortedBy { it.position }.mapNotNull { it.toGridItem(byPackage) }
            ResolvedLayout(dock, grid)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ResolvedLayout(emptyList(), emptyList()))

    val dockItems: StateFlow<List<LauncherGridItem>> = resolvedLayout
        .map { it.dock }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val gridItems: StateFlow<List<LauncherGridItem>> = resolvedLayout
        .map { it.grid }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private fun GridNode.toGridItem(byPackage: Map<String, TvApp>): LauncherGridItem? = when (this) {
        is GridNode.App -> byPackage[packageName]?.let { LauncherGridItem.AppItem(it) }
        is GridNode.Folder -> {
            val folderApps = appPackages.mapNotNull { byPackage[it] }
            if (folderApps.isEmpty()) null else LauncherGridItem.FolderItem(id, name, folderApps)
        }
    }

    private val _editMode = MutableStateFlow(EditModeState())
    val editMode: StateFlow<EditModeState> = _editMode.asStateFlow()

    private val _openFolderId = MutableStateFlow<String?>(null)
    val openFolder: StateFlow<LauncherGridItem.FolderItem?> =
        combine(_openFolderId, gridItems) { id, items ->
            if (id == null) null else items.filterIsInstance<LauncherGridItem.FolderItem>().find { it.id == id }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** Whether the currently-open folder ([openFolder]) should land on its own rename field rather than its first app tile — set per-[openFolder] call, not derived from [editMode] after the fact, since a successful merge already exits Edit Mode (see [confirmMerge]) before this is read. */
    private val _openFolderRenameMode = MutableStateFlow(false)
    val openFolderRenameMode: StateFlow<Boolean> = _openFolderRenameMode.asStateFlow()

    private val _optionsMenu = MutableStateFlow<OptionsMenuState?>(null)
    val optionsMenu: StateFlow<OptionsMenuState?> = _optionsMenu.asStateFlow()

    private val _pendingMerge = MutableStateFlow<PendingMerge?>(null)
    val pendingMerge: StateFlow<PendingMerge?> = _pendingMerge.asStateFlow()

    private val _launches = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Emits the instant [onAppClick] or [onProgramClick] begins a launch; the home surface zooms away on it. No replay, so a recomposed launcher does not repeat it. */
    val launches: SharedFlow<Unit> = _launches.asSharedFlow()

    private val _homeRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Emits each time the home surface is asked to return to its resting state. No replay: a launcher composed afterwards already starts there. */
    val homeRequests: SharedFlow<Unit> = _homeRequests.asSharedFlow()

    /**
     * Home pressed on the home screen, or Back at its root: closes every
     * overlay, leaves Edit Mode, and hands focus back to the first dock tile.
     * Recording that tile as focused up front expands the Top Shelf and makes
     * a freshly composed dock start there.
     */
    fun requestHome() {
        _pendingMerge.value = null
        closeOptionsMenu()
        exitEditMode()
        closeFolder()
        when (val first = dockItems.value.firstOrNull()) {
            is LauncherGridItem.AppItem -> onAppFocused(first.app)
            else -> _focusedItemId.value = null
        }
        _homeRequests.tryEmit(Unit)
    }

    fun onAppFocused(app: TvApp) {
        _focusedApp.value = app
        _focusedItemId.value = app.packageName
    }

    /** Folder tiles have no [TvApp] to give [onAppFocused] — Edit Mode's long-press entry point still needs to know a folder tile is what's focused. */
    fun onFolderFocused(folderId: String) {
        _focusedItemId.value = folderId
    }

    fun onAppClick(app: TvApp, origin: LaunchOrigin? = null) {
        _launches.tryEmit(Unit)
        launchApp(app, origin)
    }

    /** Tier 3 (§3.1.2) — launches a Content Rows program's own deep link, falling back to the app itself if it has none. */
    fun onProgramClick(program: ChannelProgram) {
        val app = _focusedApp.value ?: return
        _launches.tryEmit(Unit)
        launchContent(program.intentUri, app)
    }

    /**
     * Tier 3 poster quality — `ContentCarousel`'s per-program `ArtworkSource`
     * policy, replacing the old always-portrait-gated
     * `resolveTmdbBackdropUrl`. [channelArtWidth]/[channelArtHeight] are the
     * program's own art's *real decoded* pixel dimensions (not just
     * [ChannelProgram.posterAspectRatio], which the source app self-reports
     * and which says nothing about resolution) — `ContentCarousel` decodes
     * these itself before calling this, since this ViewModel has no
     * Context/Coil dependency by design; `null` when the program has no
     * [ChannelProgram.posterArtUri] to decode in the first place.
     *
     * Decision tree (see [ArtworkSource]'s own doc for the full matrix this
     * implements):
     * - [ArtworkSource.Native]: [ResolvedArtwork.UseChannelArt] immediately,
     *   no network calls at all.
     * - Both providers are searched (whichever have a configured key). TMDB
     *   is called *first* — not for final art-quality preference (TVDB's
     *   `includesText` still wins that, a provider-declared claim harder
     *   than TMDB's `xx`/`null` language-tagging convention) but because
     *   TMDB is the one with real watch-provider data to verify a candidate
     *   is actually available on [com.peartv.launcher.domain.model.TvApp.tmdbProviderId]
     *   for the app this program belongs to; TVDB then only accepts one of
     *   its own candidates if it cross-references back to that same
     *   verified TMDB id, rather than trusting its own less reliable
     *   ranking (see each repository's own `searchBackdrop` doc — confirmed
     *   on-device both steps are necessary, not defensive).
     * - [ArtworkSource.Online]: a confirmed-clean match wins if one exists;
     *   otherwise any match at all; otherwise [ResolvedArtwork.UseTier2Icon]
     *   — channel art is *never* shown under this setting, by design.
     * - [ArtworkSource.Automatic]: a confirmed-clean match wins immediately,
     *   even if channel art would otherwise pass (an opportunistic upgrade,
     *   not just a repair). Otherwise, channel art is kept if it clears the
     *   reactive bar ([LandscapeAspectRatioThreshold] plus a real resolution
     *   floor); otherwise any provider match; otherwise
     *   [ResolvedArtwork.UseTier2Icon].
     */
    suspend fun resolveArtwork(
        program: ChannelProgram,
        channelArtWidth: Int?,
        channelArtHeight: Int?,
    ): ResolvedArtwork {
        val source = settingsRepository.artworkSource.first()
        if (source == ArtworkSource.Native) return ResolvedArtwork.UseChannelArt

        val tvdbKey = settingsRepository.tvdbApiKey.first()?.takeIf { it.isNotBlank() }
        val tmdbKey = settingsRepository.tmdbApiKey.first()?.takeIf { it.isNotBlank() }

        // TMDB runs *first*, not TVDB, despite TVDB's own `includesText` still
        // winning the final art-quality preference below — TMDB is the one
        // with real, populated watch-provider data to actually verify a
        // match against the app this program's channel belongs to
        // (`tmdbProviderId`, already curated per-app for Tier 1's own use).
        // Confirmed on-device this matters: TVDB's own network/company
        // fields were empty for the exact record its search ranked highest,
        // so it had nothing reliable of its own to disambiguate a same-named
        // wrong match with. `expectedProviderId` `null` (app not curated)
        // degrades both providers back to their prior best-effort,
        // unverified matching — see each repository's own doc.
        val expectedProviderId = focusedApp.value?.tmdbProviderId
        val tmdbMatch = tmdbKey?.let { tmdbRepository.searchBackdrop(program.title, it, expectedProviderId) }
        val tvdbMatch = tvdbKey?.let { tvdbRepository.searchBackdrop(program.title, it, tmdbMatch?.sourceTmdbId) }
        val confirmedClean: ArtworkMatch? = listOfNotNull(tvdbMatch, tmdbMatch).firstOrNull { it.isConfirmedClean }
        val anyMatch = confirmedClean ?: tvdbMatch ?: tmdbMatch

        return if (source == ArtworkSource.Online) {
            anyMatch?.toResolvedArtwork() ?: ResolvedArtwork.UseTier2Icon
        } else {
            // Automatic.
            if (confirmedClean != null) return confirmedClean.toResolvedArtwork()
            val channelArtClearsBar = program.posterArtUri != null &&
                program.posterAspectRatio >= LandscapeAspectRatioThreshold &&
                channelArtWidth != null && channelArtWidth >= MinAcceptableArtWidth &&
                channelArtHeight != null && channelArtHeight >= MinAcceptableArtHeight
            if (channelArtClearsBar) {
                ResolvedArtwork.UseChannelArt
            } else {
                anyMatch?.toResolvedArtwork() ?: ResolvedArtwork.UseTier2Icon
            }
        }
    }

    private fun ArtworkMatch.toResolvedArtwork() = ResolvedArtwork.OnlineMatch(backdropUrl, width, height)

    // --- Options popover: opened by a single long-press on whatever's focused ---

    fun openOptionsMenu() {
        val id = _focusedItemId.value ?: return
        _optionsMenu.value = OptionsMenuState(id)
    }

    fun closeOptionsMenu() {
        _optionsMenu.value = null
    }

    /** "Edit Home Screen" — the popover's own action that starts Edit Mode; a long-press alone no longer does this directly (user-directed revision). Only the tile the popover was opened on becomes active/draggable — not a whole-grid free-navigate jiggle (a scope call, not a technical limitation: real tvOS lets you roam between jiggling tiles before grabbing one, which needs its own focus-navigation design this pass doesn't build). */
    fun startEditHomeScreen() {
        val id = _optionsMenu.value?.targetId ?: return
        closeOptionsMenu()
        _editMode.value = EditModeState(isActive = true, activeId = id)
        pendingMergeCandidate = null
    }

    fun exitEditMode() {
        _editMode.value = EditModeState()
        pendingMergeCandidate = null
    }

    /**
     * [pendingMergeCandidate] is captured *before* the swap below runs, on
     * every press — not just once a hold is detected — specifically so a
     * following hold-repeat merges with whichever neighbor was actually
     * adjacent when the press started. Confirmed on-device this ordering
     * matters: capturing it only after a hold was already detected found
     * whatever [move]'s own first-press swap had *just* made adjacent
     * instead — one cell further along than the neighbor the user was
     * actually aiming at, skipping the intended target entirely. See
     * [GridLayoutEngine.mergeTarget]'s own doc for the full reasoning.
     */
    private var pendingMergeCandidate: String? = null

    fun moveActive(direction: DpadDirection, columnCount: Int) {
        val activeId = _editMode.value.activeId ?: return
        val before = layout.value
        pendingMergeCandidate = GridLayoutEngine.mergeTarget(before, activeId, direction, columnCount)?.packageName
        viewModelScope.launch {
            val after = GridLayoutEngine.move(before, activeId, direction, columnCount)
            if (after == before) return@launch
            layoutRepository.setLayout(after)
        }
    }

    /**
     * The held-direction half of Grid Reordering §8 (drag-to-merge) —
     * [LauncherScreen]'s key handling calls this instead of [moveActive]
     * once a direction press starts auto-repeating, rather than continuing
     * to swap through neighbor after neighbor. Reads [pendingMergeCandidate]
     * ([moveActive] already captured it, before its own swap ran) rather
     * than re-deriving a target from the tile's *current* position — see
     * that property's own doc for why. Unlike an ordinary move, this
     * doesn't touch [layout] itself yet — it only populates [pendingMerge]
     * so [LauncherScreen] can show a confirmation prompt first (user-
     * directed: an accidental hold shouldn't silently fold two apps
     * together with no way back). [confirmMerge]/[cancelMerge] resolve it.
     * No candidate at all (a folder, the grid edge, or the active tile is
     * currently in the dock, where merging is never offered) simply leaves
     * [pendingMerge] `null`, so a hold that doesn't land on anything
     * mergeable does nothing rather than something surprising.
     */
    fun requestMerge() {
        val activeId = _editMode.value.activeId ?: return
        val targetPackageName = pendingMergeCandidate ?: return
        val activeLabel = appsByPackage.value[activeId]?.label ?: return
        val targetLabel = appsByPackage.value[targetPackageName]?.label ?: return
        _pendingMerge.value = PendingMerge(activeId, targetPackageName, activeLabel, targetLabel)
    }

    /**
     * Confirms a pending merge — same folder-naming/ID convention as
     * [optionsNewFolder] (a category-derived name, a fresh UUID), no menu
     * step, but otherwise the identical kind of folder. Exits Edit Mode (the
     * active tile no longer independently exists — it's inside the new
     * folder now, exactly as a real tvOS drag-drop ends the moment it lands
     * on another icon) and opens the new folder straight into its own
     * rename field (user-directed) — [openFolder]'s `enterRenameMode`, not a
     * universal "always focus the title" default; see that function's doc
     * for why an *ordinary* folder open shouldn't do the same.
     */
    fun confirmMerge() {
        val pending = _pendingMerge.value ?: return
        _pendingMerge.value = null
        viewModelScope.launch {
            val current = layout.value
            val name = appsByPackage.value[pending.targetPackageName]?.category ?: DefaultFolderName
            val folderId = UUID.randomUUID().toString()
            val after = GridLayoutEngine.mergeById(current, pending.activeId, pending.targetPackageName, folderId, name) ?: return@launch
            layoutRepository.setLayout(after)
            exitEditMode()
            openFolder(folderId, enterRenameMode = true)
        }
    }

    /** Dismisses the confirmation prompt without changing [layout] — Edit Mode is untouched, so the user lands right back where the hold started, active tile still picked up. */
    fun cancelMerge() {
        _pendingMerge.value = null
    }

    // --- "Move to…" (the popover's own submenu) + "Delete App" ---

    /** "+ New Folder" inside "Move to…" — always a single-app folder at creation (the target itself); a second app only ever joins later via another "Move to \"<folder>\"" selection, not a drag/hover gesture (dropped in favor of this explicit path — user-directed). */
    fun optionsNewFolder() {
        val targetId = _optionsMenu.value?.targetId ?: return
        viewModelScope.launch {
            val current = layout.value
            val node = current.find { it.stableId() == targetId } as? GridNode.App ?: return@launch
            val name = appsByPackage.value[node.packageName]?.category ?: DefaultFolderName
            val folderId = UUID.randomUUID().toString()
            val folder = GridNode.Folder(folderId, name, node.position, isDock = false, appPackages = listOf(node.packageName))
            val updated = (current.filterNot { it.stableId() == targetId } + folder).renumbered()
            layoutRepository.setLayout(updated)
            closeOptionsMenu()
            openFolder(folderId, enterRenameMode = true)
        }
    }

    fun optionsMoveToFolder(folderId: String) {
        val targetId = _optionsMenu.value?.targetId ?: return
        viewModelScope.launch {
            val current = layout.value
            val node = current.find { it.stableId() == targetId } as? GridNode.App ?: return@launch
            val updated = current.mapNotNull { n ->
                when {
                    n.stableId() == targetId -> null
                    n is GridNode.Folder && n.id == folderId -> n.copy(appPackages = n.appPackages + node.packageName)
                    else -> n
                }
            }.renumbered()
            layoutRepository.setLayout(updated)
            closeOptionsMenu()
        }
    }

    /** "Home Screen" inside "Move to…" — ejects a folder member back to the root grid (§6). Only ever shown/called when the target is actually inside a folder (`OptionsMenu`'s own `isInsideFolder` gate). "Move to Top Row" was dropped entirely (user-directed: dock reordering already works by dragging in Edit Mode; the menu entry added a second, redundant path). */
    fun optionsEjectFromFolder() {
        val targetId = _optionsMenu.value?.targetId ?: return
        viewModelScope.launch {
            val current = layout.value
            val parentFolder = current.filterIsInstance<GridNode.Folder>().find { targetId in it.appPackages } ?: return@launch
            layoutRepository.setLayout(ejectFromFolderInternal(current, parentFolder, targetId))
            closeOptionsMenu()
        }
    }

    fun optionsDeleteApp() {
        val targetId = _optionsMenu.value?.targetId ?: return
        closeOptionsMenu()
        requestUninstall(targetId)
    }

    // --- §5/§6: folder modal, renaming, ejection ---

    fun openFolder(folderId: String, enterRenameMode: Boolean = false) {
        _openFolderId.value = folderId
        _openFolderRenameMode.value = enterRenameMode
    }

    fun closeFolder() {
        _openFolderId.value = null
        _openFolderRenameMode.value = false
    }

    fun renameFolder(folderId: String, newName: String) {
        if (newName.isBlank()) return
        viewModelScope.launch {
            val updated = layout.value.map { if (it is GridNode.Folder && it.id == folderId) it.copy(name = newName) else it }
            layoutRepository.setLayout(updated)
        }
    }

    /** §6 — ejects one app back to the root grid; auto-dissolves the folder (per §6) if that leaves it with exactly one app. */
    fun ejectFromFolder(folderId: String, packageName: String) {
        viewModelScope.launch {
            val current = layout.value
            val folder = current.filterIsInstance<GridNode.Folder>().find { it.id == folderId } ?: return@launch
            layoutRepository.setLayout(ejectFromFolderInternal(current, folder, packageName))
            if (folder.appPackages.size <= 2) closeFolder()
        }
    }

    private fun ejectFromFolderInternal(nodes: List<GridNode>, folder: GridNode.Folder, packageName: String): List<GridNode> {
        val remaining = folder.appPackages.filterNot { it == packageName }
        val gridCount = nodes.count { !it.isDock }
        val ejected = GridNode.App(packageName, position = gridCount, isDock = false)
        val withoutFolder = nodes.filterNot { it.stableId() == folder.id }
        val replacement: GridNode? = when {
            remaining.isEmpty() -> null
            remaining.size == 1 -> GridNode.App(remaining[0], folder.position, folder.isDock)
            else -> folder.copy(appPackages = remaining)
        }
        return (withoutFolder + listOfNotNull(replacement) + ejected).renumbered()
    }

    private companion object {
        const val DefaultFolderName = "Folder"
    }
}

/** Manual factory — no DI framework in this scaffold (§2.1/PearTvLauncherApplication is the object graph root). */
class LauncherViewModelFactory(
    private val getInstalledApps: GetInstalledAppsUseCase,
    private val launchApp: LaunchAppUseCase,
    private val launchContent: LaunchContentUseCase,
    private val requestUninstall: RequestUninstallUseCase,
    private val settingsRepository: SettingsRepository,
    private val tmdbRepository: TmdbRepository,
    private val tvdbRepository: TvdbRepository,
    private val channelsRepository: ChannelsRepository,
    private val layoutRepository: LayoutRepository,
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        @Suppress("UNCHECKED_CAST")
        return LauncherViewModel(
            getInstalledApps,
            launchApp,
            launchContent,
            requestUninstall,
            settingsRepository,
            tmdbRepository,
            tvdbRepository,
            channelsRepository,
            layoutRepository,
        ) as T
    }
}
