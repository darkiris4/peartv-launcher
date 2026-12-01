package com.peartv.launcher.domain.model

import android.graphics.Bitmap

/**
 * Layered tile art, drawn back to front with a different parallax shift per
 * layer so a focused tile reads as having depth. [background] is opaque;
 * [middle] and [foreground] are transparent where the layers behind show
 * through. [middle] is optional.
 */
data class TileLayers(
    val background: Bitmap,
    val middle: Bitmap?,
    val foreground: Bitmap,
)
