package com.peartv.launcher.ui.launcher

import androidx.annotation.DrawableRes
import com.peartv.launcher.R

/** Package name of the 64-bit RetroArch build distributed outside the Play Store. */
private const val RetroArchPackageName = "com.retroarch.aarch64"

/**
 * Bundled tile art that replaces an app's own banner/icon, keyed by package
 * name. [dark] is used when the active theme's background is dark, [light]
 * otherwise. Both are 640x381 and `drawable-nodpi`, so they are never rescaled
 * by density before [AppTile] / [HeroBanner] crop them to fit.
 *
 * Apps not listed here keep whatever art they declare themselves.
 */
private data class TileArtOverride(@DrawableRes val dark: Int, @DrawableRes val light: Int)

private val TileArtOverrides: Map<String, TileArtOverride> = mapOf(
    SystemSettingsPackageName to TileArtOverride(R.drawable.settings_tile_dark, R.drawable.settings_tile_light),
    RetroArchPackageName to TileArtOverride(R.drawable.retroarch_tile_dark, R.drawable.retroarch_tile_light),
)

/** Drawable to show instead of [packageName]'s own art, or `null` when the app has no override. */
@DrawableRes
fun tileArtOverrideFor(packageName: String, isDarkBackground: Boolean): Int? =
    TileArtOverrides[packageName]?.let { if (isDarkBackground) it.dark else it.light }
