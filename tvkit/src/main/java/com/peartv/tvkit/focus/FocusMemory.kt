package com.peartv.tvkit.focus

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.focus.FocusRequester

/**
 * Remembers the last element focused within one screen layer (Home, or a
 * detail page) so focus can go straight back to it when an overlay on top
 * closes — tvOS's "back lands where you were".
 *
 * Every [tvOSFocusable] registers itself here on focus gain. This replaces a
 * `focusRestorer()` on the whole Home screen, which on the Shield stopped
 * Compose from entering nested groups (D-pad Down from Library's section pills
 * wrapped back to the tab bar instead of reaching the grid).
 */
class FocusMemory {
    internal var last: FocusRequester? = null
    private var saved: FocusRequester? = null

    /**
     * Call when an overlay opens. When the overlay later closes, Compose parks
     * focus on *something* in this layer before we get to restore it, which
     * would overwrite [last] — so restore from this snapshot instead.
     */
    fun save() {
        saved = last
    }

    /** Re-focuses the element saved by [save]; false if there is none or it has left the composition. */
    fun restore(): Boolean = saved?.let { runCatching { it.requestFocus() }.getOrDefault(false) } ?: false
}

/** The [FocusMemory] of the screen layer a focusable belongs to; null = don't remember. */
val LocalFocusMemory = staticCompositionLocalOf<FocusMemory?> { null }
