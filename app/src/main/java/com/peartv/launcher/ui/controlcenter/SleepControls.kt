package com.peartv.launcher.ui.controlcenter

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent

/** The device-admin component that lets the launcher lock the screen; it holds no other policy. */
class SleepAdminReceiver : DeviceAdminReceiver()

/** Locks the screen when the sleep timer set from Control Center runs out. */
class SleepTimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        SleepControls.clearTimer(context)
        SleepControls.lockScreen(context)
    }
}

/**
 * Puts the television to sleep through a device admin limited to locking the
 * screen, now or after a timer. Without the admin active, [lockScreen] does
 * nothing and returns false.
 */
object SleepControls {
    private const val PrefsName = "control_center"
    private const val TimerAtKey = "sleep_timer_at"

    /** The timer lengths Control Center cycles through, in minutes; 0 is off. */
    val TimerMinutes = listOf(0, 15, 30, 60, 120)

    fun adminComponent(context: Context) = ComponentName(context, SleepAdminReceiver::class.java)

    fun isAdmin(context: Context): Boolean =
        context.getSystemService(DevicePolicyManager::class.java).isAdminActive(adminComponent(context))

    /** The system screen that activates the admin; many TVs do not have it, so callers handle failure. */
    fun adminRequest(context: Context): Intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
        .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent(context))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** The adb command that activates the admin where the system screen is missing. */
    fun adminCommand(context: Context): String =
        "adb shell dpm set-active-admin ${adminComponent(context).flattenToShortString()}"

    fun lockScreen(context: Context): Boolean {
        if (!isAdmin(context)) return false
        context.getSystemService(DevicePolicyManager::class.java).lockNow()
        return true
    }

    /** Minutes left on the timer, rounded up; 0 when none is set. */
    fun remainingMinutes(context: Context, now: Long = System.currentTimeMillis()): Int {
        val at = prefs(context).getLong(TimerAtKey, 0L)
        return if (at > now) ((at - now + 59_999L) / 60_000L).toInt() else 0
    }

    /** Moves the timer to the next length after the one nearest to [remaining]. */
    fun cycleTimer(context: Context, remaining: Int) {
        val next = TimerMinutes.firstOrNull { it > remaining } ?: 0
        if (next == 0) clearTimer(context) else setTimer(context, next)
    }

    private fun setTimer(context: Context, minutes: Int) {
        val at = System.currentTimeMillis() + minutes * 60_000L
        prefs(context).edit().putLong(TimerAtKey, at).apply()
        context.getSystemService(AlarmManager::class.java)
            .setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, timerIntent(context))
    }

    fun clearTimer(context: Context) {
        prefs(context).edit().remove(TimerAtKey).apply()
        context.getSystemService(AlarmManager::class.java).cancel(timerIntent(context))
    }

    private fun timerIntent(context: Context) = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, SleepTimerReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun prefs(context: Context) = context.getSharedPreferences(PrefsName, Context.MODE_PRIVATE)
}
