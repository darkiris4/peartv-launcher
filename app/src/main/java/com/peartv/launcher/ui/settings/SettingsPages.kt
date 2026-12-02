package com.peartv.launcher.ui.settings

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.net.Uri
import android.provider.Settings
import android.view.Display
import android.view.InputDevice
import com.peartv.launcher.ui.controlcenter.Profile

/** Builds the pages of Settings, in the order tvOS lists them. */
internal fun buildSettingsPages(): Map<String, SettingsPage> {
    val tree = TreeBuilder()
    with(tree) {
        val about = page("general/about", "About") {
            info("Name") { DeviceInfo.name(it) }
            info("Model") { DeviceInfo.model() }
            info("Software Version") { DeviceInfo.androidVersion() }
            info("Build") { DeviceInfo.build() }
            info("Resolution") { DeviceInfo.resolution(it) }
            info("Network") { DeviceInfo.connectionType(it) }
            info("Serial Number") { SystemBridge.identifiers?.serial }
            info("IP Address") { DeviceInfo.ipAddress(it) }
            info("Wi-Fi Address") { SystemBridge.identifiers?.wifiAddress }
            info("Ethernet Address") { SystemBridge.identifiers?.ethernetAddress }
            info("Bluetooth Address") { SystemBridge.identifiers?.bluetoothAddress }
            go("About PearTV", SettingsRoute.About)
        }

        val timeZone = dynamic("general/time-zone", "Time Zone", closesOnPick = true) { context ->
            val current = java.util.TimeZone.getDefault().id
            val zones = if (TimeZones.any { it.second == current }) TimeZones else TimeZones + (current to current)
            zones.map { (label, id) ->
                SettingsRow.Option(
                    title = label,
                    selected = { id == current },
                    enabled = { SystemBridge.reachable },
                    pick = { SystemBridge.setTimeZone(it, id) },
                )
            }
        }

        val dateAndTime = dynamic("general/date-and-time", "Date and Time") { context ->
            listOf(
                SettingsRow.Toggle(
                    "Set Automatically",
                    allTogether(globalSetting("auto_time").asSwitch(), globalSetting("auto_time_zone").asSwitch()),
                    description = "Take the date, time and time zone from the network",
                ),
                SettingsRow.Toggle("24-Hour Time", systemSetting("time_12_24").asSwitch(on = "24", off = "12")),
                SettingsRow.Go(
                    "Time Zone", timeZone,
                    value = { java.util.TimeZone.getDefault().id.substringAfterLast('/').replace('_', ' ') },
                    description = if (SystemBridge.reachable) "Used when Set Automatically is off" else "Needs the PearTV System add-on",
                ),
            )
        }
        val language = page("general/language-and-region", "Language and Region") {
            info("Language") { DeviceInfo.language() }
            info("Region") { DeviceInfo.region() }
            action(
                "Change Language",
                description = "Android's own language list: the language of the whole TV is changed there",
            ) { openAndroid(it, Settings.ACTION_LOCALE_SETTINGS, Settings.ACTION_SETTINGS) }
        }

        val privacy = page("general/privacy", "Privacy and Security") {
            toggle(
                "Location Services",
                secureSetting("location_mode").asSwitch(on = "3", off = "0"),
                description = "Let apps and the TV find where it is",
            )
        }

        val installed = dynamic("apps/installed", "Installed Apps") { context ->
            installedApps(context).map { app ->
                SettingsRow.Go(app.label, SettingsRoute.Page("apps/app/${app.packageName}", app.label))
            }
        }

        val storage = page("general/storage", "Manage Storage") {
            info("Used") { DeviceInfo.storageUsed(it) }
            info("Available") { DeviceInfo.storageFree(it) }
            info("Capacity") { DeviceInfo.storageTotal(it) }
            go("Installed Apps", installed)
        }

        val general = page("general", "General") {
            go("About", about)
            go("Appearance", SettingsRoute.Appearance)
            pick(
                "Sleep After",
                secureSetting("sleep_timeout"),
                listOf(
                    "15 minutes" to "900000", "30 minutes" to "1800000", "1 hour" to "3600000",
                    "6 hours" to "21600000", "12 hours" to "43200000", "24 hours" to "86400000", "Never" to "-1",
                ),
                description = "How long the TV stays on with nothing happening before it goes to sleep",
            )
            go("Language and Region", language)
            go("Date and Time", dateAndTime)
            go("Privacy and Security", privacy)
            go("Manage Storage", storage)
            go("Legal and Regulatory", SettingsRoute.Licenses)
        }

        val captioning = page("accessibility/captioning", "Subtitles and Captioning") {
            toggle("Closed Captions", secureSetting("accessibility_captioning_enabled").asSwitch())
            pick(
                "Style",
                secureSetting("accessibility_captioning_preset"),
                listOf(
                    "Default" to "-1", "White on Black" to "0", "Black on White" to "1",
                    "Yellow on Black" to "2", "Yellow on Blue" to "3",
                ),
                fallback = "-1",
            )
            pick(
                "Text Size",
                secureSetting("accessibility_captioning_font_scale"),
                listOf(
                    "Very Small" to "0.25", "Small" to "0.5", "Medium" to "1.0",
                    "Large" to "1.5", "Very Large" to "2.0",
                ),
                fallback = "1.0",
            )
        }

        val hdr = dynamic("video-audio/hdr", "HDR") { context ->
            val supported = supportedHdrTypes(context)
            if (supported.isEmpty()) {
                listOf(SettingsRow.Note("This display does not report any HDR formats."))
            } else {
                supported.map { type -> SettingsRow.Toggle(hdrName(type), HdrTypeSetting(type)) }
            }
        }

        val videoAudio = page("video-audio", "Video and Audio") {
            heading("Video")
            info("Resolution") { DeviceInfo.resolution(it) }
            go("HDR", hdr, description = "Choose which HDR formats the TV may use")
            pick(
                "Match Frame Rate",
                secureSetting("match_content_frame_rate"),
                listOf("Never" to "0", "Seamless only" to "1", "Always" to "2"),
                description = "Switch the display to the frame rate of the video being played",
            )
            heading("Audio")
            pick(
                "Surround Sound",
                globalSetting("encoded_surround_output"),
                listOf("Automatic" to "0", "Never" to "1", "Always" to "2"),
                description = "Whether the TV sends Dolby and DTS audio to a receiver as it is",
                fallback = "0",
            )
            heading("Subtitles")
            go("Subtitles and Captioning", captioning)
            heading("Calibration")
            rows += SettingsRow.Screen("Color Bars", "Test pattern for setting the TV's colour and contrast") { close -> ColorBars(close) }
            action(
                "Reset Video and Audio Settings",
                description = "Return frame rate matching, surround sound and HDR to the system's defaults",
                confirmation = "Frame rate matching, surround sound and the HDR choices go back to the system's defaults.",
            ) {
                secureSetting("match_content_frame_rate").write(it, "0")
                globalSetting("encoded_surround_output").write(it, "0")
                globalSetting("user_disabled_hdr_formats").write(it, "")
            }
        }

        val screenSaver = screenSaverPages()

        val accessibility = dynamic("accessibility", "Accessibility") { context ->
            buildList {
                add(SettingsRow.Heading("Vision"))
                add(SettingsRow.Go("Reduce Motion and Transparency", SettingsRoute.Appearance))
                add(optionsGo("accessibility/text-size", "Text Size", systemSetting("font_scale"),
                    listOf("Small" to "0.85", "Default" to "1.0", "Large" to "1.15", "Larger" to "1.3", "Largest" to "1.5"),
                    fallback = "1.0"))
                add(SettingsRow.Toggle("Bold Text", secureSetting("font_weight_adjustment").asSwitch(on = "300", off = "0")))
                add(SettingsRow.Toggle("Increase Contrast", secureSetting("high_text_contrast_enabled").asSwitch()))
                add(optionsGo("accessibility/color-filters", "Color Filters", ColorFilterSetting,
                    listOf(
                        "Off" to "-1", "Grayscale" to "0", "Red/Green Filter" to "11",
                        "Green/Red Filter" to "12", "Blue/Yellow Filter" to "13",
                    ), fallback = "-1"))
                add(SettingsRow.Toggle("Invert Colors", secureSetting("accessibility_display_inversion_enabled").asSwitch()))
                if (ScreenReaderSetting.isInstalled(context)) {
                    add(SettingsRow.Toggle("Screen Reader", ScreenReaderSetting, description = "Speaks what is on the screen"))
                }
                add(SettingsRow.Heading("Hearing"))
                add(SettingsRow.Go("Subtitles and Captioning", captioning))
            }
        }

        val bluetooth = dynamic("remotes/bluetooth", "Bluetooth") { context ->
            if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                listOf(
                    SettingsRow.Note("Allow PearTV to see paired Bluetooth devices."),
                    SettingsRow.Action("Allow Access") {
                        (it as? Activity)?.requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 1)
                    },
                )
            } else {
                val paired = pairedDevices(context)
                buildList {
                    if (paired.isEmpty()) add(SettingsRow.Note("No Bluetooth devices are paired."))
                    paired.forEach { (name, connected) -> add(SettingsRow.Info(name) { if (connected) "Connected" else "Not connected" }) }
                    add(SettingsRow.Action(
                        "Pair a New Device",
                        description = "Android's Bluetooth screen: pairing is done there",
                    ) { openAndroid(it, Settings.ACTION_BLUETOOTH_SETTINGS, AddAccessory, Settings.ACTION_SETTINGS) })
                }
            }
        }

        val controllers = dynamic("remotes/controllers", "Game Controllers") { _ ->
            val names = connectedControllers()
            if (names.isEmpty()) listOf(SettingsRow.Note("No game controllers are connected."))
            else names.map { name -> SettingsRow.Info(name) { "Connected" } }
        }

        val homeTheater = page("remotes/home-theater", "Home Theater Control") {
            toggle("Control TVs and Receivers", globalSetting("hdmi_control_enabled", default = "1").asSwitch(),
                description = "Use HDMI-CEC so the TV and this box can control each other")
            toggle("Turn Off Connected Devices", globalSetting("hdmi_control_auto_device_off_enabled", default = "1").asSwitch(),
                description = "Turn the TV off when this box goes to sleep")
            toggle("Turn On With This Box", globalSetting("hdmi_control_auto_wakeup_enabled", default = "1").asSwitch(),
                description = "Turn the TV on when this box wakes up")
            toggle("Volume Control", globalSetting("hdmi_cec_volume_control_enabled", default = "1").asSwitch(),
                description = "Use the remote's volume keys for the TV or receiver")
        }

        val remotes = page("remotes", "Remotes and Devices") {
            heading("Other Devices")
            go("Bluetooth", bluetooth)
            go("Game Controllers", controllers)
            heading("Home Theater Control")
            go("Home Theater Control", homeTheater)
        }

        val peartv = page("apps/peartv", "PearTV") {
            go("Home Screen", SettingsRoute.HomeScreen)
            go("Content Sources", SettingsRoute.ContentSources)
            go("About and Reset", SettingsRoute.System)
        }

        val apps = page("apps", "Apps") {
            go("PearTV", peartv)
            go("Installed Apps", installed)
        }

        val network = page("network", "Network") {
            info("Connection") { DeviceInfo.connectionType(it) }
            info("IP Address") { DeviceInfo.ipAddress(it) }
            info("Subnet Mask") { DeviceInfo.subnetMask(it) }
            info("Router") { DeviceInfo.router(it) }
            info("DNS") { DeviceInfo.dnsServers(it) }
            info("Ethernet Address") { SystemBridge.identifiers?.ethernetAddress }
            info("Wi-Fi Address") { SystemBridge.identifiers?.wifiAddress }
            action(
                "Wi-Fi Networks",
                description = "Android's own network list: joining a network is done there",
            ) { openAndroid(it, Settings.ACTION_WIFI_SETTINGS, Settings.ACTION_SETTINGS) }
            action(
                "VPN",
                description = "Android's own VPN screen",
            ) { openAndroid(it, Settings.ACTION_VPN_SETTINGS, Settings.ACTION_SETTINGS) }
        }

        val system = dynamic("system", "System") { context ->
            listOf(
                SettingsRow.Action(
                    "Software Updates",
                    description = "The updater of the system the TV runs",
                ) { openUpdates(it) },
                SettingsRow.Action(
                    "Restart",
                    description = if (SystemBridge.reachable) "Restart the TV" else "Needs the PearTV System add-on",
                    enabled = { SystemBridge.reachable },
                    confirmation = "The TV restarts now. Anything playing stops.",
                ) { SystemBridge.restart(it) },
            )
        }

        val pictureColour = pickerPage(
            "users/picture-colour", "Picture Colour", ProfileColourSetting,
            Profile.Colours.map { it.name to it.name },
        ) { Profile.colourName }
        val pictureStyle = dynamic("users/picture-style", "Picture Style", closesOnPick = true) { context ->
            val styles = buildList {
                add(Profile.StyleInitial)
                add(Profile.StyleSilhouette)
                if (Profile.photo != null) add(Profile.StylePhoto)
            }
            styles.map { style ->
                SettingsRow.Option(title = style, selected = { Profile.style == style }) { Profile.chooseStyle(it, style) }
            }
        }
        val users = dynamic("users", "Users and Accounts") { context ->
            Profile.load(context)
            listOf(
                SettingsRow.Heading("Profile"),
                SettingsRow.Screen("Name", description = Profile.name.ifBlank { "Not set" }) { close -> ProfileNameEntry(close) },
                SettingsRow.Go("Picture Colour", pictureColour, value = { Profile.colourName }),
                SettingsRow.Go("Picture Style", pictureStyle, value = { Profile.style }),
                SettingsRow.Heading("Photo"),
                SettingsRow.Screen("Choose Photo", description = "Send one from your phone") { close -> ProfilePhotoFlow(adjustOnly = false, close) },
            ) + (if (Profile.hasSource(context)) listOf(
                SettingsRow.Screen("Adjust Photo", description = "Move or resize the circle") { close -> ProfilePhotoFlow(adjustOnly = true, close) },
                SettingsRow.Action("Remove Photo", confirmation = "The picture goes back to a colour with your initial.") { Profile.removePhoto(it) },
            ) else emptyList()) + SettingsRow.Note("The picture shows in the status bar and in Control Center.")
        }

        page("root", "Settings") {
            go("General", general)
            go("Users and Accounts", users)
            go("Video and Audio", videoAudio)
            go("Screen Saver", screenSaver)
            go("Accessibility", accessibility)
            go("Remotes and Devices", remotes)
            go("Apps", apps)
            go("Network", network)
            go("System", system)
        }
    }
    return tree.pages
}

/** A page made on the fly for one installed app, found by "apps/app/<package>". */
internal fun dynamicPage(id: String): SettingsPage? {
    DynamicPickers.find(id)?.let { return it }
    val prefix = "apps/app/"
    if (!id.startsWith(prefix)) return null
    val packageName = id.removePrefix(prefix)
    return SettingsPage(id, packageName) { context ->
        val packages = context.packageManager
        val info = runCatching { packages.getPackageInfo(packageName, 0) }.getOrNull()
            ?: return@SettingsPage listOf(SettingsRow.Note("This app is no longer installed."))
        val removable = info.applicationInfo?.let { it.flags and ApplicationInfo.FLAG_SYSTEM == 0 } == true
        listOf(
            SettingsRow.Info("Version") { info.versionName },
            SettingsRow.Info("Package") { packageName },
            SettingsRow.Action("Open", enabled = { packages.getLaunchIntentForPackage(packageName) != null ||
                packages.getLeanbackLaunchIntentForPackage(packageName) != null }) {
                (packages.getLaunchIntentForPackage(packageName) ?: packages.getLeanbackLaunchIntentForPackage(packageName))
                    ?.let { intent -> it.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            },
            SettingsRow.Action("Delete App", description = "Android asks you to confirm", enabled = { removable }) {
                it.startActivity(
                    Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            },
        )
    }
}

/** The time zones offered, as (name, id): the main zones of the world rather than every city. */
private val TimeZones = listOf(
    "Hawaii" to "Pacific/Honolulu", "Alaska" to "America/Anchorage", "Pacific Time" to "America/Los_Angeles",
    "Arizona" to "America/Phoenix", "Mountain Time" to "America/Denver", "Central Time" to "America/Chicago",
    "Eastern Time" to "America/New_York", "Atlantic Time" to "America/Halifax", "Newfoundland" to "America/St_Johns",
    "Mexico City" to "America/Mexico_City", "Sao Paulo" to "America/Sao_Paulo", "UTC" to "UTC",
    "London" to "Europe/London", "Central Europe" to "Europe/Paris", "Eastern Europe" to "Europe/Athens",
    "Moscow" to "Europe/Moscow", "Dubai" to "Asia/Dubai", "Karachi" to "Asia/Karachi", "India" to "Asia/Kolkata",
    "Bangkok" to "Asia/Bangkok", "China" to "Asia/Shanghai", "Tokyo" to "Asia/Tokyo", "Seoul" to "Asia/Seoul",
    "Sydney" to "Australia/Sydney", "Auckland" to "Pacific/Auckland",
)

private val StartAfterOptions = listOf(
    "2 minutes" to "120000", "5 minutes" to "300000", "10 minutes" to "600000", "15 minutes" to "900000",
    "30 minutes" to "1800000", "1 hour" to "3600000", "Never" to "2147483647",
)

private fun TreeBuilder.screenSaverPages(): SettingsRoute.Page {
    val choose = dynamic("screensaver/current-selection", "Current Selection", closesOnPick = true) { context ->
        val current = Dreams.current(context)
        buildList {
            Dreams.installed(context).forEach { dream ->
                add(SettingsRow.Option(
                    title = dream.label,
                    selected = { current == dream.component },
                    enabled = { hasSecureSettingsAccess(it) },
                    pick = { Dreams.select(it, dream.component) },
                ))
            }
            add(SettingsRow.Option(
                title = "None",
                selected = { current == null },
                enabled = { hasSecureSettingsAccess(it) },
                pick = { Dreams.select(it, null) },
            ))
        }
    }

    val startSetting = systemSetting("screen_off_timeout")
    val startLabel = { context: Context -> StartAfterOptions.firstOrNull { it.second == startSetting.read(context) }?.first }
    val startAfter = pickerPage("screensaver/start-after", "Start After", startSetting, StartAfterOptions, startLabel)

    return dynamic("screensaver", "Screen Saver") { context ->
        val current = Dreams.current(context)
        val label = Dreams.installed(context).firstOrNull { it.component == current }?.label
            ?: current?.let { Dreams.labelOf(context, it) } ?: "None"
        buildList {
            add(SettingsRow.Go("Current Selection", choose, value = { label }))
            add(SettingsRow.Go("Start After", startAfter, value = startLabel))
            add(SettingsRow.Action(
                "Preview",
                description = if (Dreams.previewIntent(context) != null) "Start the screensaver now" else "Preview works with the aerial screensaver",
                enabled = { Dreams.previewIntent(it) != null },
            ) { Dreams.previewIntent(it)?.let { intent -> it.startActivity(intent) } })
            if (Dreams.isAerialViewsInstalled(context)) {
                add(SettingsRow.Heading("Aerials"))
                add(SettingsRow.Action(
                    "Videos and Sources",
                    description = "The aerial screensaver's own settings: which videos play, where from, and in what quality",
                ) { Dreams.launchIntent(it)?.let { intent -> it.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } })
            } else {
                add(SettingsRow.Note("For aerial videos like tvOS, install the free Aerial Views app. It then appears here as Aerials."))
            }
        }
    }
}

private fun optionsGo(
    id: String,
    title: String,
    setting: Setting<String>,
    options: List<Pair<String, String>>,
    fallback: String? = null,
): SettingsRow.Go {
    val chosen = { context: Context ->
        val stored = setting.read(context) ?: fallback
        options.firstOrNull { it.second == stored }?.first
    }
    val route = SettingsRoute.Page(id, title)
    DynamicPickers.register(route, setting, options, chosen)
    return SettingsRow.Go(title, route, value = chosen)
}

/** Pickers made by dynamic pages, kept so [SettingsTree.find] can open them. */
internal object DynamicPickers {
    private val pages = HashMap<String, SettingsPage>()

    fun register(
        route: SettingsRoute.Page,
        setting: Setting<String>,
        options: List<Pair<String, String>>,
        chosen: (Context) -> String?,
    ) {
        pages[route.id] = SettingsPage(route.id, route.title, closesOnPick = true) { context ->
            val current = chosen(context)
            options.map { (label, stored) ->
                SettingsRow.Option(
                    title = label,
                    selected = { label == current },
                    enabled = { setting.canWrite(it) },
                    pick = { setting.write(it, stored) },
                )
            }
        }
    }

    fun find(id: String): SettingsPage? = pages[id]
}

/** Opens the first of [screens] the TV has: an action, or "package/Activity" for a screen without one. */
private fun openAndroid(context: Context, vararg screens: String) {
    for (screen in screens) {
        try {
            val intent = ComponentName.unflattenFromString(screen)?.let { Intent().setComponent(it) } ?: Intent(screen)
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: ActivityNotFoundException) {
            // Try the next screen.
        } catch (_: SecurityException) {
            // A screen this app may not open: try the next.
        }
    }
}

/** Android TV Settings' screen for pairing a remote, controller or other accessory. */
private const val AddAccessory = "com.android.tv.settings/.accessories.AddAccessoryActivity"

private fun openUpdates(context: Context) {
    val lineage = Intent().setComponent(ComponentName("org.lineageos.updater", "org.lineageos.updater.UpdatesActivity"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(lineage)
    } catch (_: ActivityNotFoundException) {
        openAndroid(context, "android.settings.SYSTEM_UPDATE_SETTINGS", Settings.ACTION_DEVICE_INFO_SETTINGS, Settings.ACTION_SETTINGS)
    }
}

private class InstalledApp(val label: String, val packageName: String)

private fun installedApps(context: Context): List<InstalledApp> {
    val packages = context.packageManager
    return packages.getInstalledApplications(PackageManager.GET_META_DATA)
        .filter { it.packageName != context.packageName }
        .filter { packages.getLaunchIntentForPackage(it.packageName) != null || packages.getLeanbackLaunchIntentForPackage(it.packageName) != null }
        .map { InstalledApp(it.loadLabel(packages).toString(), it.packageName) }
        .sortedBy { it.label.lowercase() }
}

private fun pairedDevices(context: Context): List<Pair<String, Boolean>> = try {
    val adapter = context.getSystemService(BluetoothManager::class.java).adapter
    adapter?.bondedDevices.orEmpty().map { device ->
        val connected = device.javaClass.methods.firstOrNull { it.name == "isConnected" }
            ?.let { runCatching { it.invoke(device) as? Boolean }.getOrNull() } == true
        (device.name ?: device.address) to connected
    }
} catch (_: SecurityException) {
    emptyList()
}

private fun connectedControllers(): List<String> = InputDevice.getDeviceIds().toList().mapNotNull { InputDevice.getDevice(it) }
    .filter { device ->
        !device.isVirtual && !device.name.startsWith("virtual", ignoreCase = true) && (device.sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
            device.sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK)
    }
    .map { it.name }

private fun supportedHdrTypes(context: Context): List<Int> =
    context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        ?.mode?.supportedHdrTypes?.toList().orEmpty().sorted()

private fun hdrName(type: Int): String = when (type) {
    Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> "Dolby Vision"
    Display.HdrCapabilities.HDR_TYPE_HDR10 -> "HDR10"
    Display.HdrCapabilities.HDR_TYPE_HLG -> "HLG"
    Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS -> "HDR10+"
    else -> "HDR format $type"
}

/** One HDR format the user may switch off; the system keeps the disabled ones as a comma separated list. */
private class HdrTypeSetting(private val type: Int) : Setting<Boolean> {
    private val disabled = globalSetting("user_disabled_hdr_formats")

    private fun disabledTypes(context: Context): Set<Int> =
        disabled.read(context).orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()

    override fun read(context: Context): Boolean = type !in disabledTypes(context)

    override fun write(context: Context, value: Boolean): Boolean {
        val now = disabledTypes(context).toMutableSet()
        if (value) now -= type else now += type
        return disabled.write(context, now.sorted().joinToString(","))
    }

    override fun canWrite(context: Context) = disabled.canWrite(context)
}

/** Android's colour correction: one filter number plus a switch, shown as a single choice. */
private object ColorFilterSetting : Setting<String> {
    private val enabled = secureSetting("accessibility_display_daltonizer_enabled")
    private val filter = secureSetting("accessibility_display_daltonizer")

    override fun read(context: Context): String? =
        if (enabled.read(context) == "1") filter.read(context) else "-1"

    override fun write(context: Context, value: String): Boolean =
        if (value == "-1") enabled.write(context, "0") else filter.write(context, value) && enabled.write(context, "1")

    override fun canWrite(context: Context) = enabled.canWrite(context)
}

/** TalkBack, switched on by listing it among the enabled accessibility services. */
private object ScreenReaderSetting : Setting<Boolean> {
    private const val Service = "com.google.android.marvin.talkback/com.google.android.marvin.talkback.TalkBackService"
    private val services = secureSetting("enabled_accessibility_services")
    private val master = secureSetting("accessibility_enabled")

    fun isInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo("com.google.android.marvin.talkback", 0)
    }.isSuccess

    private fun listed(context: Context): List<String> =
        services.read(context).orEmpty().split(':').filter { it.isNotBlank() }

    override fun read(context: Context): Boolean = Service in listed(context)

    override fun write(context: Context, value: Boolean): Boolean {
        val now = listed(context).toMutableList()
        if (value) { if (Service !in now) now += Service } else now -= Service
        return services.write(context, now.joinToString(":")) && master.write(context, if (now.isEmpty()) "0" else "1")
    }

    override fun canWrite(context: Context) = services.canWrite(context)
}
