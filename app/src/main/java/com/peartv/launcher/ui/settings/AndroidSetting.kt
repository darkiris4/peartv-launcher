package com.peartv.launcher.ui.settings

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings

/**
 * One value a Settings row shows and changes. Reads never need a permission;
 * [canWrite] says whether a write can succeed, so a row can show itself as
 * unavailable instead of failing when it is chosen.
 */
interface Setting<T> {
    fun read(context: Context): T?
    fun write(context: Context, value: T): Boolean
    fun canWrite(context: Context): Boolean = true
}

/** True once the launcher holds the right to change secure and global settings. */
fun hasSecureSettingsAccess(context: Context): Boolean =
    context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

/** The three tables of Android's settings provider. */
enum class SettingsTable { Secure, Global, System }

/**
 * A raw value in one of the settings tables, as text. Android keeps some keys
 * from ordinary apps even to read; for those the value this app last wrote is
 * remembered and shown instead, so the row still reflects the user's choice.
 */
class AndroidSetting(
    private val table: SettingsTable,
    private val key: String,
    /** What the system does while the key has never been set. */
    private val default: String? = null,
) : Setting<String> {
    private fun remembered(context: Context) =
        context.getSharedPreferences(MirrorFile, Context.MODE_PRIVATE)

    private val mirrorKey get() = "$table.$key"

    override fun read(context: Context): String? {
        val resolver = context.contentResolver
        val stored = try {
            when (table) {
                SettingsTable.Secure -> Settings.Secure.getString(resolver, key)
                SettingsTable.Global -> Settings.Global.getString(resolver, key)
                SettingsTable.System -> Settings.System.getString(resolver, key)
            }
        } catch (_: SecurityException) {
            remembered(context).getString(mirrorKey, null)
        }
        return stored ?: default
    }

    override fun write(context: Context, value: String): Boolean {
        val resolver = context.contentResolver
        val written = try {
            when (table) {
                SettingsTable.Secure -> Settings.Secure.putString(resolver, key, value)
                SettingsTable.Global -> Settings.Global.putString(resolver, key, value)
                SettingsTable.System -> Settings.System.putString(resolver, key, value)
            }
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            // Android refuses some keys to any app; that row simply does not change.
            false
        }
        if (written) remembered(context).edit().putString(mirrorKey, value).apply()
        return written
    }

    override fun canWrite(context: Context): Boolean = hasSecureSettingsAccess(context)

    private companion object {
        const val MirrorFile = "settings_values"
    }
}

fun secureSetting(key: String, default: String? = null): Setting<String> = AndroidSetting(SettingsTable.Secure, key, default)
fun globalSetting(key: String, default: String? = null): Setting<String> = AndroidSetting(SettingsTable.Global, key, default)
fun systemSetting(key: String, default: String? = null): Setting<String> = AndroidSetting(SettingsTable.System, key, default)

/** A text setting seen as a switch: [on] and [off] are the stored texts. */
fun Setting<String>.asSwitch(on: String = "1", off: String = "0"): Setting<Boolean> = object : Setting<Boolean> {
    override fun read(context: Context): Boolean? = this@asSwitch.read(context)?.let { it == on }
    override fun write(context: Context, value: Boolean) = this@asSwitch.write(context, if (value) on else off)
    override fun canWrite(context: Context) = this@asSwitch.canWrite(context)
}

/** Several settings that change together as one switch. */
fun allTogether(vararg settings: Setting<Boolean>): Setting<Boolean> = object : Setting<Boolean> {
    override fun read(context: Context): Boolean? = settings.first().read(context)
    override fun write(context: Context, value: Boolean) = settings.map { it.write(context, value) }.all { it }
    override fun canWrite(context: Context) = settings.all { it.canWrite(context) }
}
