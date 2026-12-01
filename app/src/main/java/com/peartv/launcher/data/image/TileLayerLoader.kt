package com.peartv.launcher.data.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.peartv.launcher.domain.model.TileLayers
import java.io.File

private const val LayerDirectory = "tile-layers"

/**
 * Reads per-app layered tile art from the app's external files directory:
 *
 *     tile-layers/<package name>/back.png
 *     tile-layers/<package name>/middle.png   (optional)
 *     tile-layers/<package name>/front.png
 *
 * No layered art ships in the APK. Files are copied to the device separately
 * and picked up the next time the app list is built. Layers are authored at
 * 400x240, with essential content kept clear of the outer 5% on every side.
 */
class TileLayerLoader(private val context: Context) {

    /** The layers for [packageName], or null unless both required files decode. */
    fun load(packageName: String): TileLayers? {
        val root = context.getExternalFilesDir(LayerDirectory) ?: return null
        val directory = File(root, packageName)
        if (!directory.isDirectory) return null
        val background = decode(File(directory, "back.png")) ?: return null
        val foreground = decode(File(directory, "front.png")) ?: return null
        return TileLayers(background, decode(File(directory, "middle.png")), foreground)
    }

    private fun decode(file: File): Bitmap? {
        if (!file.isFile) return null
        val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.HARDWARE }
        return BitmapFactory.decodeFile(file.path, options)
    }
}
