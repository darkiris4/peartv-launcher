package com.peartv.launcher

import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import com.peartv.launcher.ui.controlcenter.ControlCenter
import com.peartv.launcher.ui.launcher.RenderTuning
import com.peartv.launcher.ui.launcher.LocalRenderTuning
import com.peartv.launcher.ui.launcher.LocalGlassArtworkHost
import com.peartv.launcher.ui.launcher.GlassArtworkHost
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.content.Intent
import android.content.res.Configuration
import android.provider.Settings
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.animation.doOnEnd
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.peartv.launcher.domain.repository.ThemeMode
import com.peartv.launcher.domain.usecase.GetInstalledAppsUseCase
import com.peartv.launcher.domain.usecase.LaunchAppUseCase
import com.peartv.launcher.domain.usecase.LaunchContentUseCase
import com.peartv.launcher.domain.usecase.RequestUninstallUseCase
import com.peartv.launcher.ui.launcher.LauncherScreen
import com.peartv.launcher.ui.launcher.LauncherViewModel
import com.peartv.launcher.ui.launcher.LauncherViewModelFactory
import com.peartv.launcher.ui.launcher.LocalTransparencyEffectsEnabled
import com.peartv.launcher.ui.launcher.StatusBar
import com.peartv.tvkit.motion.LocalReduceMotion
import com.peartv.tvkit.motion.TvSprings
import com.peartv.tvkit.sound.LocalTvSounds
import com.peartv.tvkit.sound.TvSounds
import com.peartv.launcher.ui.motion.homeTransitionModifier
import com.peartv.tvkit.motion.isReduceMotionEnabled
import com.peartv.launcher.ui.motion.predictiveBackTransform
import com.peartv.launcher.ui.settings.SettingsRoute
import com.peartv.launcher.ui.settings.SettingsScreen
import com.peartv.launcher.ui.settings.SettingsViewModel
import com.peartv.launcher.ui.settings.SettingsViewModelFactory
import com.peartv.launcher.ui.theme.PearTvLauncherTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Hosts the launcher and the settings screen (originally §4's narrowly-scoped
 * surface, since expanded per an explicit new ask into a real tvOS-style
 * hierarchy — see `ui/settings/SettingsScreen.kt`'s own doc) as two states of
 * a single Compose surface — still no `Navigation-Compose` dependency for
 * just two top-level screens; a plain enum + `mutableStateOf` for [Screen]
 * itself remains simpler than a nav-graph. Settings' own internal drill-down
 * needs a real back stack now that it's 3 levels deep in places (see the
 * `settingsBackStack` below) — that's a small `mutableStateListOf`, not
 * `Navigation-Compose` either.
 */
class MainActivity : ComponentActivity() {

    private var launcherViewModel: LauncherViewModel? = null

    /** Set while another activity has covered this one since it was last resumed. */
    private var coveredSinceResume = false
    private lateinit var sounds: TvSounds

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            sounds.onBack()
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onDestroy() {
        sounds.release()
        super.onDestroy()
    }

    override fun onStop() {
        super.onStop()
        coveredSinceResume = true
    }

    override fun onPostResume() {
        super.onPostResume()
        coveredSinceResume = false
    }

    /**
     * Home pressed while the launcher is already on screen rests the home
     * surface. Arriving from another app delivers the same intent, possibly
     * after the activity has restarted but always before it resumes; focus then
     * stays where it was.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ActionOpenControlCenter) controlCenterRequests.value++
        val isHome = intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)
        if (isHome && !coveredSinceResume) {
            launcherViewModel?.requestHome()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (intent?.action == ActionOpenControlCenter) controlCenterRequests.value++
        // First statement, before anything else — installSplashScreen()
        // captures whatever theme is active on the activity *right now*
        // (Theme.PearTvLauncher.Starting, from the manifest, since nothing
        // has called `setTheme()` yet) to read its windowSplashScreen*
        // attributes. Calling it any later — e.g. after the `setTheme()`
        // call below — would have it read attributes off our own runtime
        // dark/light theme instead, which doesn't declare any, silently
        // losing the branded icon.
        val splashScreen = installSplashScreen()

        val app = application as PearTvLauncherApplication
        // Read once, synchronously, before super.onCreate() — DataStore's
        // own Flow is async, but the pre-Compose window theme (below) and
        // this Activity's first Compose frame both need the real persisted
        // value immediately, not several frames later. Confirmed on-device:
        // without this, a light-theme user's cold launch painted the dark
        // windowBackground (themes.xml's default), then rendered the whole
        // Compose UI fully dark-themed for a frame or more, then popped to
        // light once the async read finally landed — a jarring whole-UI
        // color flash on every launch that dark-theme users never hit,
        // since their default already matched. A local DataStore read is a
        // small, already-open file — blocking main thread for it briefly at
        // startup is the same trade every "wait for real prefs before first
        // frame" splash pattern makes.
        val initialThemeMode = runBlocking { app.settingsRepository.themeMode.first() }
        // `Automatic` has no async Flow to read here — the system's own
        // light/dark appearance is a synchronous `Configuration` read, same
        // as `themeMode` itself needing to be resolved before the very
        // first frame (this method's own doc, above).
        val initialDarkTheme = when (initialThemeMode) {
            ThemeMode.Dark -> true
            ThemeMode.Light -> false
            ThemeMode.Automatic ->
                (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        }
        setTheme(if (initialDarkTheme) R.style.Theme_PearTvLauncher else R.style.Theme_PearTvLauncher_Light)

        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        sounds = TvSounds(applicationContext)

        // Flipped from exactly one place: `onFirstArtworkReady` below, once
        // `PearTvLauncherApp`'s own `currentDockArtwork` — the same signal
        // that feeds the dock's blur pipeline — sees the hero carousel's
        // first real artwork Bitmap land. Everything that reads or writes
        // this (this condition, the fallback `launch` below, and the
        // Compose callback) runs on the main thread, so a plain captured
        // `var` needs no synchronization.
        var isLauncherContentReady = false
        splashScreen.setKeepOnScreenCondition { !isLauncherContentReady }
        // Ceiling for whatever `isLauncherContentReady` is waiting on never
        // arriving — a slow/failed first artwork fetch (bad network,
        // first-run empty cache), or simply no hero content to load at all
        // (a Tier 1/2 app with no carousel never populates `dockBackdrop`
        // in the first place — indistinguishable from "never arrives" from
        // here, and correctly falls back the same way). Past this, show the
        // Launcher as-is with whatever default/placeholder backdrop state
        // it currently has rather than hold the splash indefinitely.
        lifecycleScope.launch {
            delay(SplashMaxHoldMillis)
            isLauncherContentReady = true
        }

        // Custom exit: the system default is an instant cut. This crossfades
        // the splash icon out while fading the real content in underneath —
        // both directions at once, not just the icon fading to reveal
        // already-fully-opaque content — kept short so the exit itself never
        // reads as the slow part, however fast or slow the wait above was.
        splashScreen.setOnExitAnimationListener { splashScreenView ->
            val contentView = findViewById<View>(android.R.id.content)
            contentView.alpha = 0f
            val iconFadeOut = ObjectAnimator.ofFloat(splashScreenView.iconView, View.ALPHA, 1f, 0f)
            val contentFadeIn = ObjectAnimator.ofFloat(contentView, View.ALPHA, 0f, 1f)
            AnimatorSet().apply {
                playTogether(iconFadeOut, contentFadeIn)
                duration = SplashExitAnimationMillis
                interpolator = AccelerateDecelerateInterpolator()
                doOnEnd { splashScreenView.remove() }
                start()
            }
        }

        setContent {
            val launcherViewModel: LauncherViewModel = viewModel(
                factory = LauncherViewModelFactory(
                    getInstalledApps = GetInstalledAppsUseCase(app.launcherAppRepository),
                    launchApp = LaunchAppUseCase(app.appLauncher),
                    launchContent = LaunchContentUseCase(app.appLauncher),
                    requestUninstall = RequestUninstallUseCase(app.appLauncher),
                    settingsRepository = app.settingsRepository,
                    tmdbRepository = app.tmdbRepository,
                    tvdbRepository = app.tvdbRepository,
                    channelsRepository = app.channelsRepository,
                    layoutRepository = app.layoutRepository,
                ),
            )
            val settingsViewModel: SettingsViewModel = viewModel(
                factory = SettingsViewModelFactory(app.settingsRepository, initialThemeMode),
            )
            this.launcherViewModel = launcherViewModel
            PearTvLauncherApp(
                launcherViewModel = launcherViewModel,
                settingsViewModel = settingsViewModel,
                sounds = sounds,
                onFirstArtworkReady = { isLauncherContentReady = true },
            )
        }
    }
}

/** Ceiling for [MainActivity.onCreate]'s splash `setKeepOnScreenCondition` — see its own doc for what this is a fallback against. */
private const val SplashMaxHoldMillis = 3000L

/** [MainActivity.onCreate]'s splash exit crossfade duration — user-directed range, ~200-250ms. */
private const val SplashExitAnimationMillis = 220L

private enum class Screen { Launcher, Settings }

/** How often cold start checks whether the launcher has drawn its first frame. */
private const val FirstFramePollMillis = 100L

/**
 * User-directed: a plain crossfade (no slide/scale/zoom) — cheap on Shield
 * hardware, matching the same reasoning already applied to the dock's own
 * blur work (extra compositing layers there cost real frame time; a
 * `Screen.Launcher`↔`Screen.Settings` swap is a much bigger subtree than a
 * single dock panel, so the same caution applies more, not less). Kept to
 * this alone unless a plain crossfade genuinely reads as insufficient once
 * seen running on-device — not assumed in advance.
 */
private const val ScreenTransitionMillis = 280

@Composable
private fun PearTvLauncherApp(
    launcherViewModel: LauncherViewModel,
    settingsViewModel: SettingsViewModel,
    sounds: TvSounds,
    // Called (possibly more than once — idempotent) once the launcher
    // content has rendered enough to be captured for the Settings backdrop.
    // MainActivity's splash screen holds itself open until this fires (or
    // its own fallback timeout elapses) — see its own doc.
    onFirstArtworkReady: () -> Unit,
) {
    val themeMode by settingsViewModel.themeMode.collectAsStateWithLifecycle()
    // `Automatic` resolves live against the system's own light/dark
    // appearance (recomposes if it changes while the app is open); `Light`/
    // `Dark` stay the fixed choices they always were. `PearTvLauncherTheme`
    // itself is unchanged — still just a plain `darkTheme: Boolean`.
    val isDarkTheme = when (themeMode) {
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
        ThemeMode.Automatic -> isSystemInDarkTheme()
    }
    var screen by remember { mutableStateOf(Screen.Launcher) }
    val scope = rememberCoroutineScope()
    // The single shared capture layer the launcher's hero/carousel records
    // itself into (`BackdropCapture`, `BackdropBlur.kt`) so the dock, the
    // status pill, and — via a periodic snapshot below — the Settings
    // backdrop can each redraw a live blurred crop of it. Owned here because
    // `StatusBar` is a sibling of the whole launcher screen, not a
    // descendant of it.
    val backdropLayer = rememberGraphicsLayer()
    // A still snapshot of the launcher content for `SettingsPageScaffold`'s
    // frosted backdrop, kept above the `when (screen)` swap so it survives
    // it — the `Screen.Launcher` branch is fully disposed the instant
    // `screen` flips to `Settings`, so there's no live content to blur once
    // Settings is showing. Taken when
    // Settings is opened; `null` if no capture has succeeded, which falls
    // back to a flat fill.
    var cachedSettingsBackdrop by remember { mutableStateOf<ImageBitmap?>(null) }
    // The system signal (LocalReduceMotion's own doc) is read once at
    // startup — Android TV isn't a device class where it gets toggled
    // mid-session — and OR'd with Appearance > Reduce Motion, a live user
    // override (`SettingsRepository.reduceMotionEnabled`'s own doc for why
    // this exists alongside the system signal rather than replacing it):
    // either one being true skips tilt/springs everywhere
    // `ui/focus/TvFocusable.kt` reads this. Every focus animation there
    // consults this to skip tilt entirely and snap (not spring)
    // scale/elevation.
    val context = LocalContext.current
    val systemReduceMotion = remember { context.isReduceMotionEnabled() }
    val reduceMotionOverride by settingsViewModel.reduceMotionEnabled.collectAsStateWithLifecycle()
    val reduceMotion = systemReduceMotion || reduceMotionOverride
    val transparencyEffectsEnabled by settingsViewModel.transparencyEffectsEnabled.collectAsStateWithLifecycle()

    val navigationSoundsEnabled by settingsViewModel.navigationSoundsEnabled.collectAsStateWithLifecycle()
    SideEffect { sounds.enabled = navigationSoundsEnabled }

    // A home request also leaves Settings.
    LaunchedEffect(launcherViewModel) {
        launcherViewModel.homeRequests.collect { screen = Screen.Launcher }
    }

    val renderTuning = remember { RenderTuning.read(context) }
    val glassArtworkHost = remember { GlassArtworkHost() }

    CompositionLocalProvider(
        LocalRenderTuning provides renderTuning,
        LocalGlassArtworkHost provides glassArtworkHost,
        LocalReduceMotion provides reduceMotion,
        LocalTvSounds provides sounds,
        LocalTransparencyEffectsEnabled provides (transparencyEffectsEnabled && renderTuning.glass),
    ) {
    PearTvLauncherTheme(darkTheme = isDarkTheme) {
        AnimatedContent(
            targetState = screen,
            transitionSpec = {
                fadeIn(animationSpec = tween(ScreenTransitionMillis)) togetherWith
                    fadeOut(animationSpec = tween(ScreenTransitionMillis))
            },
            label = "screenTransition",
        ) { targetScreen ->
        // Guard against the outgoing branch (still composed here, mid
        // exit-fade, during the crossfade above) staying D-pad-reachable —
        // a common TV bug: press a direction mid-transition and focus lands
        // somewhere in the *disappearing* screen instead of the incoming
        // one, since Compose's own focus-search fallback doesn't know one
        // branch is on its way out. `canFocus` set on this wrapping `Box`
        // is inherited by every descendant focus target inside it (the
        // same `FocusProperties`-ancestor-walk mechanism `settingsInitialFocus`
        // already relies on, just applied at the whole-screen level here
        // instead of a single row).
        //
        // Only the OUTGOING branch gets this modifier at all — confirmed
        // on-device that adding it unconditionally (even with `canFocus =
        // true` for the incoming branch) broke Settings' own 350ms initial-
        // focus grace window (`settingsInitialFocus`/
        // `LocalSettingsInitialFocusGraceActive`): a single gear-icon press
        // navigated Root -> Appearance in one shot. Compose's `FocusProperties`
        // ancestor walk applies the *farthest* ancestor's block last, so an
        // explicit `canFocus = true` here — even though `true` looks like a
        // no-op — was overriding the row-level `canFocus = false` set deeper
        // in the tree during the grace window. Not adding a `focusProperties`
        // node at all for the incoming branch leaves that deeper, more
        // specific gating as the only thing in play, exactly as it worked
        // before this whole-screen wrapper existed.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (targetScreen != screen) {
                        Modifier.focusProperties { canFocus = false }
                    } else {
                        Modifier
                    },
                ),
        ) {
        when (targetScreen) {
            Screen.Launcher -> {
                // The first successful capture of the hero layer shows that
                // the launcher has drawn, which releases the cold-start
                // splash (`SplashMaxHoldMillis` covers a layer that never
                // records anything).
                LaunchedEffect(Unit) {
                    while (true) {
                        delay(FirstFramePollMillis)
                        if (runCatching { backdropLayer.toImageBitmap() }.isSuccess) {
                            onFirstArtworkReady()
                            break
                        }
                    }
                }
                // User-directed: Up from the dock (via `ContentCarousel`, or
                // directly for apps with no carousel — see `LauncherScreen`)
                // should reach the settings gear. Hoisted here for the same
                // reason `dockBackdrop` is — `StatusBar` and the launcher
                // content are siblings, not parent/child.
                // Nothing above the dock is selectable any more, so Up from the top row stays where it is.
                val settingsFocusRequester = FocusRequester.Default
                // User-directed: the status pill (clock + settings gear)
                // should collapse away with the hero too, not sit as a
                // permanently-static overlay regardless of hero state.
                // Re-derives the same `isTopShelfFocused`/`expansionProgress`
                // signal `LauncherScreen` computes for the hero itself
                // (`focusedItemId` in `dockItems`) rather than threading a
                // callback out of it — `StatusBar` and the launcher content
                // are siblings here, same reason `settingsFocusRequester`
                // above is already hoisted to this shared ancestor instead
                // of owned by either child.
                val focusedItemId by launcherViewModel.focusedItemId.collectAsStateWithLifecycle()
                val dockItems by launcherViewModel.dockItems.collectAsStateWithLifecycle()
                val dockPackageNames = remember(dockItems) { dockItems.map { it.id }.toSet() }
                val isTopShelfFocused = focusedItemId == null || focusedItemId in dockPackageNames
                var isTopShelfIdle by remember { mutableStateOf(false) }
                var controlCenterOpen by remember { mutableStateOf(false) }
                // The system add-on asks for Control Center when Home is held.
                val controlCenterAsked by controlCenterRequests.collectAsStateWithLifecycle()
                LaunchedEffect(controlCenterAsked) { if (controlCenterAsked > 0) controlCenterOpen = true }
                val openFolder by launcherViewModel.openFolder.collectAsStateWithLifecycle()
                val statusBarAlpha by animateFloatAsState(
                    targetValue = if (isTopShelfFocused && !isTopShelfIdle && openFolder == null && !controlCenterOpen) 1f else 0f,
                    animationSpec = if (reduceMotion) snap() else TvSprings.TopShelfExpansion,
                    label = "statusBarCollapse",
                )
                // Settings draws a still of the launcher behind itself, taken
                // while the launcher is still composed. A cold layer leaves
                // the previous still in place.
                val openAppSettings: () -> Unit = {
                    scope.launch {
                        runCatching { backdropLayer.toImageBitmap() }
                            .onSuccess { cachedSettingsBackdrop = it }
                        screen = Screen.Settings
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(homeTransitionModifier(launcherViewModel.launches)),
                ) {
                    LauncherRoute(
                        viewModel = launcherViewModel,
                        backdropLayer = backdropLayer,
                        settingsFocusRequester = settingsFocusRequester,
                        // The dedicated Settings tile opens PearTV's own
                        // settings; the status pill's button opens Control Center,
                        // which holds a button for Android's system settings.
                        onOpenAppSettings = openAppSettings,
                        onIdleChange = { isTopShelfIdle = it },
                        idleAllowed = true,
                    )
                    StatusBar(
                        backdropLayer = backdropLayer,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(24.dp)
                            // Faded without an offscreen layer, whose bounds would
                            // cut off the picture the clear glass bends into view.
                            .graphicsLayer {
                                alpha = statusBarAlpha.coerceIn(0f, 1f)
                                compositingStrategy = CompositingStrategy.ModulateAlpha
                            },
                    )
                    if (controlCenterOpen) {
                        ControlCenter(
                            backdropLayer = backdropLayer,
                            onClose = { controlCenterOpen = false },
                        )
                    }
                }
            }
            Screen.Settings -> {
                // A real stack, not a single enum var — the hierarchy now
                // runs 3 levels deep (Appearance → Theme →
                // Automatic/Light/Dark), which a flat "root or not" var
                // can't represent. `onNavigate` pushes; `onBack` and the
                // `predictiveBackTransform` handler below pop one entry at a
                // time — same "one level at a time" behavior the original
                // single-level version had (a sub-page always pops toward the
                // root first; only Back from the root itself returns to the
                // launcher), same layered-back convention `LauncherScreen`'s
                // own root key handling already uses for its own overlay
                // stack. Without a back handler at all here, the hardware/
                // remote BACK key falls through to the Activity's default
                // behavior (finish/move-to-back) — confirmed on-device,
                // before the original version of this handler existed, that
                // it exited the entire launcher back to whatever was
                // foregrounded before it.
                val settingsBackStack = remember { mutableStateListOf<SettingsRoute>(SettingsRoute.Root) }
                // Which sub-route each route was last navigated into from —
                // user-reported bug fix: `SettingsScreen`'s pages used to
                // always give their *first* row initial focus regardless of
                // how you'd gotten there, so Back from any sub-page landed
                // focus back at the top of the parent list instead of on the
                // row you'd actually drilled in from. Recorded on every
                // `onNavigate` push below; read back by `SettingsScreen` as
                // `focusedChildRoute` for whichever route is currently
                // showing. A plain map, not part of the back stack itself —
                // it only ever needs the *last* child per parent, and
                // outlives any single push/pop.
                val lastChildRouteByParent = remember { mutableStateMapOf<SettingsRoute, SettingsRoute>() }
                val tmdbApiKey by settingsViewModel.tmdbApiKey.collectAsStateWithLifecycle()
                val tvdbApiKey by settingsViewModel.tvdbApiKey.collectAsStateWithLifecycle()
                val artworkSource by settingsViewModel.artworkSource.collectAsStateWithLifecycle()
                val hasAnyProviderKey by settingsViewModel.hasAnyProviderKey.collectAsStateWithLifecycle()
                // Predictive-back retreat for the whole Settings subtree. Same
                // pop-one-level-at-a-time semantics the plain `BackHandler`
                // here used to have: a sub-page pops toward Root first, and
                // only Back from Root returns to the launcher. The gesture
                // (or button/D-pad back, which `PredictiveBackHandler` also
                // delivers) drives the scale/fade/slide, then commits this
                // lambda exactly once; cancelling springs it back and does
                // nothing. See `ui/motion/PredictiveBack.kt`.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .predictiveBackTransform(
                            enabled = true,
                            // Only the Back that actually leaves Settings for
                            // the launcher gets the scale/fade retreat — a
                            // sub-page pop stays on this surface, where the
                            // retreat reads as the whole screen reloading.
                            animateCommit = settingsBackStack.size == 1,
                        ) {
                            if (settingsBackStack.size > 1) {
                                settingsBackStack.removeAt(settingsBackStack.lastIndex)
                            } else {
                                screen = Screen.Launcher
                            }
                        },
                ) {
                    SettingsScreen(
                        route = settingsBackStack.last(),
                        themeMode = themeMode,
                        tmdbApiKey = tmdbApiKey,
                        tvdbApiKey = tvdbApiKey,
                        artworkSource = artworkSource,
                        hasAnyProviderKey = hasAnyProviderKey,
                        reduceMotionEnabled = reduceMotionOverride,
                        transparencyEffectsEnabled = transparencyEffectsEnabled,
                        navigationSoundsEnabled = navigationSoundsEnabled,
                        cachedBackdrop = cachedSettingsBackdrop,
                        onThemeModeChange = settingsViewModel::setThemeMode,
                        onTmdbApiKeySave = settingsViewModel::setTmdbApiKey,
                        onTvdbApiKeySave = settingsViewModel::setTvdbApiKey,
                        onArtworkSourceChange = settingsViewModel::setArtworkSource,
                        onReduceMotionChange = settingsViewModel::setReduceMotionEnabled,
                        onTransparencyEffectsChange = settingsViewModel::setTransparencyEffectsEnabled,
                        onNavigationSoundsChange = settingsViewModel::setNavigationSoundsEnabled,
                        onRefreshMetadata = launcherViewModel::refreshMetadata,
                        onResetSettings = settingsViewModel::resetSettings,
                        focusedChildRoute = lastChildRouteByParent[settingsBackStack.last()],
                        onNavigate = { target ->
                            lastChildRouteByParent[settingsBackStack.last()] = target
                            settingsBackStack.add(target)
                        },
                        onBack = { settingsBackStack.removeAt(settingsBackStack.lastIndex) },
                    )
                }
            }
        }
        }
        }
    }
    }
}

@Composable
private fun LauncherRoute(
    viewModel: LauncherViewModel,
    backdropLayer: GraphicsLayer,
    settingsFocusRequester: FocusRequester,
    onOpenAppSettings: () -> Unit,
    onIdleChange: (Boolean) -> Unit,
    idleAllowed: Boolean,
) {
    LauncherScreen(
        viewModel = viewModel,
        backdropLayer = backdropLayer,
        settingsFocusRequester = settingsFocusRequester,
        onOpenAppSettings = onOpenAppSettings,
        onIdleChange = onIdleChange,
        idleAllowed = idleAllowed,
    )
}

/** Sent by the PearTV System add-on when Home is held: show Control Center. */
private const val ActionOpenControlCenter = "com.peartv.launcher.action.OPEN_CONTROL_CENTER"

/** Counts the requests to open Control Center that arrived as intents; the screen watches it. */
private val controlCenterRequests = MutableStateFlow(0)
