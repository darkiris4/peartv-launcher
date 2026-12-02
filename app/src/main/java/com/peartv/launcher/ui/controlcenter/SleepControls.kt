package com.peartv.launcher.ui.controlcenter

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.peartv.launcher.ui.settings.SystemBridge

/** Puts the television to sleep when the sleep timer set from Control Center runs out. */
class SleepTimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        SleepControls.clearTimer(context)
        SleepControls.sleepNow(context)
    }
}

/**
 * Puts the television to sleep, now or after a timer. The sleeping itself is
 * done by the PearTV System add-on, which can lock the screen on this TV
 * where a device admin is not available; without it, [sleepNow] does nothing
 * and returns false.
 */
object SleepControls {
    private const val PrefsName = "control_center"
    private const val TimerAtKey = "sleep_timer_at"

    /** The timer lengths Control Center offers, in minutes, longest first. */
    val TimerMinutes = listOf(120, 60, 30, 15)

    fun available(context: Context): Boolean = SystemBridge.isInstalled(context)

    fun sleepNow(context: Context): Boolean {
        if (!available(context)) return false
        SystemBridge.sleep(context)
        return true
    }

    /** Minutes left on the timer, rounded up; 0 when none is set. */
    fun remainingMinutes(context: Context, now: Long = System.currentTimeMillis()): Int {
        val at = prefs(context).getLong(TimerAtKey, 0L)
        return if (at > now) ((at - now + 59_999L) / 60_000L).toInt() else 0
    }

    /** Starts the timer at [minutes], or turns it off at 0. */
    fun choose(context: Context, minutes: Int) {
        if (minutes == 0) clearTimer(context) else setTimer(context, minutes)
    }

    private fun setTimer(context: Context, minutes: Int) {
        val at = System.currentTimeMillis() + minutes * 60_000L
        prefs(context).edit().putLong(TimerAtKey, at).apply()
        // Exact, so the TV sleeps when the chosen time is up rather than minutes later.
        context.getSystemService(AlarmManager::class.java)
            .setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, timerIntent(context))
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
