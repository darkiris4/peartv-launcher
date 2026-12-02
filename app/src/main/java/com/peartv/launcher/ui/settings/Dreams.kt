package com.peartv.launcher.ui.settings

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings

/** The screensavers installed on the TV, and which one is in use. */
object Dreams {
    const val AerialViewsPackage = "com.neilturner.aerialviews"
    private const val AerialViewsPreview = "com.neilturner.aerialviews.ui.screensaver.TestActivity"

    private const val Enabled = "screensaver_enabled"
    private const val Components = "screensaver_components"
    private const val Default = "screensaver_default_component"

    data class Dream(val component: ComponentName, val label: String)

    /** Every screensaver service, the aerial one named as tvOS names it and listed first. */
    fun installed(context: Context): List<Dream> {
        val packages = context.packageManager
        val found = packages.queryIntentServices(Intent("android.service.dreams.DreamService"), PackageManager.MATCH_DEFAULT_ONLY)
            .filter { it.serviceInfo.permission == "android.permission.BIND_DREAM_SERVICE" }
            .map { info ->
                val component = ComponentName(info.serviceInfo.packageName, info.serviceInfo.name)
                val label = if (component.packageName == AerialViewsPackage) "Aerials" else info.loadLabel(packages).toString()
                Dream(component, label)
            }
        return found.sortedWith(compareBy({ it.component.packageName != AerialViewsPackage }, { it.label }))
    }

    /** The screensaver that starts, or null when none is switched on. */
    fun current(context: Context): ComponentName? {
        val resolver = context.contentResolver
        if (Settings.Secure.getInt(resolver, Enabled, 0) == 0) return null
        val chosen = Settings.Secure.getString(resolver, Components)?.split(',')?.firstOrNull()
            ?: Settings.Secure.getString(resolver, Default)
        return chosen?.let(ComponentName::unflattenFromString)
    }

    fun select(context: Context, component: ComponentName?): Boolean {
        val resolver = context.contentResolver
        return try {
            if (component == null) {
                Settings.Secure.putInt(resolver, Enabled, 0)
            } else {
                Settings.Secure.putString(resolver, Components, component.flattenToString()) &&
                    Settings.Secure.putInt(resolver, Enabled, 1)
            }
        } catch (_: SecurityException) {
            false
        }
    }

    /** The name of a screensaver service that is in use but not offered in the list, or null. */
    fun labelOf(context: Context, component: ComponentName): String? = runCatching {
        context.packageManager.getServiceInfo(component, 0).loadLabel(context.packageManager).toString()
    }.getOrNull()

    fun isAerialViewsInstalled(context: Context): Boolean = launchIntent(context) != null

    /** Opens the aerial screensaver's own app, the only place its videos and sources are set. */
    fun launchIntent(context: Context): Intent? =
        context.packageManager.getLaunchIntentForPackage(AerialViewsPackage)
            ?: context.packageManager.getLeanbackLaunchIntentForPackage(AerialViewsPackage)

    /** Starts the screensaver now, when it offers a way to: the aerial one does. */
    fun previewIntent(context: Context): Intent? {
        val component = current(context) ?: return null
        if (component.packageName != AerialViewsPackage) return null
        return Intent().setComponent(ComponentName(AerialViewsPackage, AerialViewsPreview))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
