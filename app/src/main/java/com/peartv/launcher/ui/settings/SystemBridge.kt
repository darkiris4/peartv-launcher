package com.peartv.launcher.ui.settings

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * Talks to the PearTV System add-on for the few things the launcher cannot do
 * itself: restarting the TV, setting the time zone and reading the identifiers
 * Android hides from ordinary apps. The add-on answers only to an app signed
 * with its own key, so all of this is simply unavailable when the add-on is not
 * installed, or is signed differently.
 */
object SystemBridge {
    private const val SystemPackage = "com.peartv.system"
    private const val SystemService = "com.peartv.system.BridgeService"

    private const val Ping = 1
    private const val Reboot = 2
    private const val SetTimeZone = 3
    private const val Identifiers = 4
    private const val Sleep = 5

    /** What the add-on gave for this TV; any may be missing. */
    class DeviceIdentifiers(
        val serial: String?,
        val wifiAddress: String?,
        val ethernetAddress: String?,
        val bluetoothAddress: String?,
    )

    var identifiers: DeviceIdentifiers? = null
        private set

    /** Changes whenever new information arrives, so pages showing it can refresh. */
    var revision by mutableIntStateOf(0)
        private set

    /** Set once the add-on has answered a request; false when it is missing or refuses us. */
    var reachable: Boolean = false
        private set

    fun isInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(SystemPackage, 0)
    }.isSuccess

    fun refresh(context: Context) {
        if (!isInstalled(context)) return
        send(context, Identifiers) { reply ->
            identifiers = DeviceIdentifiers(
                serial = reply.getString("serial"),
                wifiAddress = reply.getString("wifiAddress"),
                ethernetAddress = reply.getString("ethernetAddress"),
                bluetoothAddress = reply.getString("bluetoothAddress"),
            )
            revision++
        }
        send(context, Ping) {
            reachable = true
            revision++
        }
    }

    fun restart(context: Context) = send(context, Reboot)

    fun sleep(context: Context) = send(context, Sleep)

    fun setTimeZone(context: Context, id: String) =
        send(context, SetTimeZone, Bundle().apply { putString("timeZone", id) })

    private fun send(context: Context, what: Int, data: Bundle = Bundle(), onReply: ((Bundle) -> Unit)? = null) {
        val app = context.applicationContext
        val handler = Handler(Looper.getMainLooper())
        val replies = Messenger(
            Handler(Looper.getMainLooper()) { reply ->
                onReply?.invoke(reply.data)
                true
            },
        )
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                runCatching {
                    Messenger(service).send(Message.obtain(null, what).apply {
                        this.data = data
                        replyTo = replies
                    })
                }
                // The add-on has had time to answer; release the connection.
                handler.postDelayed({ runCatching { app.unbindService(this) } }, 3_000L)
            }

            override fun onServiceDisconnected(name: ComponentName) = Unit
        }
        val intent = Intent().setComponent(ComponentName(SystemPackage, SystemService))
        val bound = try {
            app.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        } catch (_: SecurityException) {
            false
        }
        if (!bound) runCatching { app.unbindService(connection) }
    }
}
