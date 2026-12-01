package com.peartv.tvkit.sound

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.staticCompositionLocalOf
import com.peartv.tvkit.R
import java.io.File

/** Gap below which a repeated focus sound is dropped, keeping a held direction key from turning into a buzz. */
private const val FocusRepeatGapMillis = 45L

/** How long after a direction key a focus change still counts as that key's doing. */
private const val NavigationWindowMillis = 400L

/** How long a direction key has to move focus before it is treated as having hit an edge. */
private const val EdgeSettleMillis = 90L

/** Overlapping sounds allowed. Enough that a quick run of moves never has to cut off a sound still decaying. */
private const val MaxStreams = 8

private const val OverrideDirectory = "sounds"

/** How much of the screen a focus move covers, which picks its sound. */
enum class FocusSound { Icon, Small, Large }

/**
 * Interface sounds for D-pad navigation: focus movement, selection, going back
 * and running into the edge of a layout. Playback is silent while [enabled] is
 * false or the system's own sound effects setting is off.
 *
 * Focus sounds follow user input only. Focus that moves on its own, such as
 * the initial request when a screen opens, makes no sound.
 *
 * Any bundled sound can be replaced by a file in the app's external files
 * directory, read when the instance is created:
 *
 *     sounds/focus.wav        tiles
 *     sounds/focus_small.wav  rows and other small controls
 *     sounds/focus_large.wav  full-screen paging
 *     sounds/select.wav
 *     sounds/back.wav
 *     sounds/edge.wav
 *
 * A missing small or large focus sound falls back to the tile one.
 */
class TvSounds(context: Context) {

    var enabled: Boolean = true

    private val resolver = context.contentResolver
    private val handler = Handler(Looper.getMainLooper())

    private val pool = SoundPool.Builder()
        .setMaxStreams(MaxStreams)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()

    private val overrides = context.getExternalFilesDir(OverrideDirectory)

    private val focusId = override("focus") ?: pool.load(context, R.raw.tvkit_focus, 1)
    private val smallFocusId = override("focus_small") ?: focusId
    private val largeFocusId = override("focus_large") ?: focusId
    private val selectId = override("select") ?: pool.load(context, R.raw.tvkit_select, 1)
    private val backId = override("back") ?: pool.load(context, R.raw.tvkit_back, 1)
    private val edgeId = override("edge") ?: pool.load(context, R.raw.tvkit_edge, 1)

    private var lastNavigationAt = 0L
    private var lastFocusSoundAt = 0L
    private var focusChanges = 0

    /**
     * A direction key went down on the focused element. [repeated] marks the
     * system's auto-repeat of a held key, which never raises the edge sound.
     */
    fun onDirectionKey(repeated: Boolean) {
        lastNavigationAt = SystemClock.uptimeMillis()
        val changesBefore = focusChanges
        handler.removeCallbacksAndMessages(null)
        if (!repeated) {
            handler.postDelayed({ if (focusChanges == changesBefore) play(edgeId) }, EdgeSettleMillis)
        }
    }

    /** An element gained focus. */
    fun onFocusMoved(kind: FocusSound = FocusSound.Icon) {
        focusChanges++
        val now = SystemClock.uptimeMillis()
        if (now - lastNavigationAt > NavigationWindowMillis) return
        if (now - lastFocusSoundAt < FocusRepeatGapMillis) return
        lastFocusSoundAt = now
        play(
            when (kind) {
                FocusSound.Icon -> focusId
                FocusSound.Small -> smallFocusId
                FocusSound.Large -> largeFocusId
            },
        )
    }

    /** A direction key changed what is on screen without moving focus, as paging a carousel does. */
    fun onPageTurned() = onFocusMoved(FocusSound.Large)

    fun onSelect() = play(selectId)

    fun onBack() = play(backId)

    fun release() {
        handler.removeCallbacksAndMessages(null)
        pool.release()
    }

    private fun override(name: String): Int? =
        overrides?.let { File(it, "$name.wav") }
            ?.takeIf { it.isFile }
            ?.let { pool.load(it.path, 1) }

    private fun play(soundId: Int) {
        if (!enabled) return
        if (Settings.System.getInt(resolver, Settings.System.SOUND_EFFECTS_ENABLED, 1) == 0) return
        pool.play(soundId, 1f, 1f, 1, 0, 1f)
    }
}

/** The sounds focusable elements report to; null keeps them silent. */
val LocalTvSounds = staticCompositionLocalOf<TvSounds?> { null }
