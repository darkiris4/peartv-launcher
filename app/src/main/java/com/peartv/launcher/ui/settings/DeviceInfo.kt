package com.peartv.launcher.ui.settings

import android.content.Context
import android.hardware.display.DisplayManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.text.format.Formatter
import android.view.Display
import java.net.Inet4Address
import java.util.Locale

/** Read-only facts about the TV that the Settings pages show. */
object DeviceInfo {
    fun name(context: Context): String? =
        Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() }

    fun model(): String = Build.MODEL

    fun androidVersion(): String = "Android ${Build.VERSION.RELEASE}"

    fun build(): String = Build.DISPLAY

    /** The display's current mode, such as "3840 x 2160 at 60 Hz". */
    fun resolution(context: Context): String? {
        val mode = context.getSystemService(DisplayManager::class.java)
            .getDisplay(Display.DEFAULT_DISPLAY)?.mode ?: return null
        return "${mode.physicalWidth} x ${mode.physicalHeight} at ${Math.round(mode.refreshRate)} Hz"
    }

    fun connectionType(context: Context): String {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork)
        return when {
            capabilities == null -> "Not connected"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Connected"
        }
    }

    fun ipAddress(context: Context): String? {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val properties = manager.getLinkProperties(manager.activeNetwork) ?: return null
        return properties.linkAddresses.map { it.address }.filterIsInstance<Inet4Address>().firstOrNull()?.hostAddress
    }

    fun storageUsed(context: Context): String {
        val stat = StatFs(Environment.getDataDirectory().path)
        return Formatter.formatFileSize(context, stat.totalBytes - stat.availableBytes)
    }

    fun storageFree(context: Context): String =
        Formatter.formatFileSize(context, StatFs(Environment.getDataDirectory().path).availableBytes)

    fun storageTotal(context: Context): String =
        Formatter.formatFileSize(context, StatFs(Environment.getDataDirectory().path).totalBytes)

    fun language(): String = Locale.getDefault().displayLanguage

    fun region(): String = Locale.getDefault().displayCountry.ifBlank { "Not set" }
}
