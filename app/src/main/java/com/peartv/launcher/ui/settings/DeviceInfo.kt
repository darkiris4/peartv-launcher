package com.peartv.launcher.ui.settings

import android.content.Context
import android.hardware.display.DisplayManager
import android.net.ConnectivityManager
import android.net.LinkProperties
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

    private fun linkProperties(context: Context): LinkProperties? {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        return manager.getLinkProperties(manager.activeNetwork)
    }

    /** The gateway the TV reaches the rest of the network through. */
    fun router(context: Context): String? = linkProperties(context)?.routes
        ?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress

    fun subnetMask(context: Context): String? {
        val prefix = linkProperties(context)?.linkAddresses?.firstOrNull { it.address is Inet4Address }?.prefixLength
            ?: return null
        val mask = if (prefix == 0) 0 else -1 shl (32 - prefix)
        return (24 downTo 0 step 8).joinToString(".") { ((mask ushr it) and 0xFF).toString() }
    }

    fun dnsServers(context: Context): String? = linkProperties(context)?.dnsServers
        ?.filterIsInstance<Inet4Address>()?.mapNotNull { it.hostAddress }?.takeIf { it.isNotEmpty() }?.joinToString(", ")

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
