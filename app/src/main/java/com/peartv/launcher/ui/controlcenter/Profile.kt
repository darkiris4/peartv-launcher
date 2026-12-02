package com.peartv.launcher.ui.controlcenter

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/** One choice of picture colour: a name and the two ends of its gradient. */
class ProfileColour(val name: String, val top: Color, val bottom: Color)

/**
 * The person using this TV: a name and a picture, kept on the device. The
 * picture is a colour with either the first letter of the name or a
 * silhouette; it shows in the status bar and in Control Center.
 */
object Profile {
    const val StyleInitial = "Initial"
    const val StyleSilhouette = "Silhouette"
    const val MaxNameLength = 24

    val Colours = listOf(
        ProfileColour("Bronze", Color(0xFF7D6A55), Color(0xFF3C342C)),
        ProfileColour("Blue", Color(0xFF4F8DF7), Color(0xFF1D3F8F)),
        ProfileColour("Green", Color(0xFF52C27A), Color(0xFF1D6B3E)),
        ProfileColour("Orange", Color(0xFFFFA043), Color(0xFFB5500F)),
        ProfileColour("Pink", Color(0xFFFF6FA5), Color(0xFF9B1F55)),
        ProfileColour("Purple", Color(0xFFA070F0), Color(0xFF51239E)),
        ProfileColour("Red", Color(0xFFFF6459), Color(0xFF9B1F1A)),
        ProfileColour("Teal", Color(0xFF3CC8C8), Color(0xFF127272)),
        ProfileColour("Graphite", Color(0xFF8A8A90), Color(0xFF38383C)),
    )

    private const val PrefsName = "profile"
    private const val NameKey = "name"
    private const val ColourKey = "colour"
    private const val StyleKey = "style"

    var name by mutableStateOf("")
        private set
    var colourName by mutableStateOf(Colours.first().name)
        private set
    var style by mutableStateOf(StyleInitial)
        private set

    private var loaded = false

    /** Changes whenever the profile does, so a page that lists it knows to redraw. */
    val revision: Int get() = name.hashCode() * 31 * 31 + colourName.hashCode() * 31 + style.hashCode()

    val colour: ProfileColour get() = Colours.firstOrNull { it.name == colourName } ?: Colours.first()

    /** The letter shown on the picture, or null while there is no name or the style is the silhouette. */
    val initial: String? get() = name.trim().firstOrNull()?.uppercase()?.takeIf { style == StyleInitial }

    /** Reads the saved profile once; later calls do nothing. */
    fun load(context: Context) {
        if (loaded) return
        val prefs = prefs(context)
        name = prefs.getString(NameKey, "").orEmpty()
        colourName = prefs.getString(ColourKey, null) ?: Colours.first().name
        style = prefs.getString(StyleKey, null) ?: StyleInitial
        loaded = true
    }

    fun rename(context: Context, value: String) {
        load(context)
        name = value.trim().take(MaxNameLength)
        prefs(context).edit().putString(NameKey, name).apply()
    }

    fun chooseColour(context: Context, value: String) {
        load(context)
        colourName = value
        prefs(context).edit().putString(ColourKey, value).apply()
    }

    fun chooseStyle(context: Context, value: String) {
        load(context)
        style = value
        prefs(context).edit().putString(StyleKey, value).apply()
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PrefsName, Context.MODE_PRIVATE)
}
