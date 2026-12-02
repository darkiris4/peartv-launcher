package com.peartv.launcher.ui.settings

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.peartv.launcher.ui.controlcenter.Profile

/** One row on a page of the Settings tree. */
sealed interface SettingsRow {
    /** A small label above a group of rows. */
    data class Heading(val text: String) : SettingsRow

    /** A paragraph of explanation; never focused. */
    data class Note(val text: String) : SettingsRow

    /** Opens another page, optionally showing the current [value] ahead of the chevron. */
    data class Go(
        val title: String,
        val to: SettingsRoute,
        val value: ((Context) -> String?)? = null,
        val description: String? = null,
    ) : SettingsRow

    /** A label and a value; left out when the value is unknown. */
    data class Info(val title: String, val value: (Context) -> String?) : SettingsRow

    data class Toggle(val title: String, val setting: Setting<Boolean>, val description: String? = null) : SettingsRow

    data class Action(
        val title: String,
        val description: String? = null,
        val enabled: (Context) -> Boolean = { true },
        /** When set, the action asks first, with this as the question. */
        val confirmation: String? = null,
        val run: (Context) -> Unit,
    ) : SettingsRow

    /** Opens a full-screen [content] over Settings; it calls its argument to close. */
    data class Screen(
        val title: String,
        val description: String? = null,
        val content: @Composable (close: () -> Unit) -> Unit,
    ) : SettingsRow

    /** One choice on a picker page. */
    data class Option(
        val title: String,
        val selected: (Context) -> Boolean,
        val enabled: (Context) -> Boolean = { true },
        val description: String? = null,
        val pick: (Context) -> Unit,
    ) : SettingsRow
}

/** A page: [rows] are worked out each time the page is shown or a setting changes. */
class SettingsPage(
    val id: String,
    val title: String,
    /** A picker page returns to the page before it once a choice is made. */
    val closesOnPick: Boolean = false,
    val rows: (Context) -> List<SettingsRow>,
) {
    val route: SettingsRoute.Page get() = SettingsRoute.Page(id, title)
}

/** The pages of Settings, built once from [buildSettingsPages]. */
object SettingsTree {
    private val pages: Map<String, SettingsPage> by lazy { buildSettingsPages() }

    val root: SettingsPage get() = pages.getValue("root")

    fun find(id: String): SettingsPage? = pages[id] ?: dynamicPage(id)
}

/** Collects pages while the tree is declared. */
class TreeBuilder {
    internal val pages = linkedMapOf<String, SettingsPage>()

    fun page(id: String, title: String, block: PageBuilder.() -> Unit): SettingsRoute.Page {
        val rows = PageBuilder(this, id).apply(block).rows.toList()
        pages[id] = SettingsPage(id, title) { rows }
        return SettingsRoute.Page(id, title)
    }

    fun dynamic(
        id: String,
        title: String,
        closesOnPick: Boolean = false,
        rows: (Context) -> List<SettingsRow>,
    ): SettingsRoute.Page {
        pages[id] = SettingsPage(id, title, closesOnPick, rows)
        return SettingsRoute.Page(id, title)
    }
}

class PageBuilder(private val tree: TreeBuilder, private val pageId: String) {
    internal val rows = mutableListOf<SettingsRow>()

    fun heading(text: String) { rows += SettingsRow.Heading(text) }
    fun note(text: String) { rows += SettingsRow.Note(text) }

    fun go(title: String, to: SettingsRoute, description: String? = null, value: ((Context) -> String?)? = null) {
        rows += SettingsRow.Go(title, to, value, description)
    }

    fun info(title: String, value: (Context) -> String?) { rows += SettingsRow.Info(title, value) }

    fun toggle(title: String, setting: Setting<Boolean>, description: String? = null) {
        rows += SettingsRow.Toggle(title, setting, description)
    }

    fun action(
        title: String,
        description: String? = null,
        enabled: (Context) -> Boolean = { true },
        confirmation: String? = null,
        run: (Context) -> Unit,
    ) {
        rows += SettingsRow.Action(title, description, enabled, confirmation, run)
    }

    /** A row showing the current choice, opening a page that lists [options] as (label, stored value). */
    fun pick(
        title: String,
        setting: Setting<String>,
        options: List<Pair<String, String>>,
        description: String? = null,
        fallback: String? = null,
    ) {
        val id = "$pageId/${title.lowercase().replace(Regex("[^a-z0-9]+"), "-")}"
        val chosen = { context: Context ->
            val stored = setting.read(context) ?: fallback
            options.firstOrNull { it.second == stored }?.first
        }
        val route = tree.pickerPage(id, title, setting, options, chosen)
        rows += SettingsRow.Go(title, route, value = chosen, description = description)
    }
}

internal fun TreeBuilder.pickerPage(
    id: String,
    title: String,
    setting: Setting<String>,
    options: List<Pair<String, String>>,
    chosen: (Context) -> String?,
): SettingsRoute.Page {
    pages[id] = SettingsPage(id, title, closesOnPick = true) {
        val current = chosen(it)
        options.map { (label, stored) ->
            SettingsRow.Option(
                title = label,
                selected = { label == current },
                enabled = { context -> setting.canWrite(context) },
                pick = { context -> setting.write(context, stored) },
            )
        }
    }
    return SettingsRoute.Page(id, title)
}

private const val LockedNote =
    "These settings are locked: this build has not been given access to the system's settings."

/** Shows [page] as a list of Settings rows. */
@Composable
fun SettingsPageContent(
    page: SettingsPage,
    focusedChildRoute: SettingsRoute?,
    onNavigate: (SettingsRoute) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var changes by remember { mutableIntStateOf(0) }
    var asking by remember { mutableStateOf<SettingsRow.Action?>(null) }
    var showing by remember { mutableStateOf<SettingsRow.Screen?>(null) }
    // New facts from the system add-on arrive after the page is shown.
    val addOnRevision = SystemBridge.revision + Profile.revision
    LaunchedEffect(page) { SystemBridge.refresh(context) }
    DisposableEffect(page) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { changes++ }
        }
        val resolver = context.contentResolver
        listOf(Settings.Secure.CONTENT_URI, Settings.Global.CONTENT_URI, Settings.System.CONTENT_URI)
            .forEach { resolver.registerContentObserver(it, true, observer) }
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    val rows = remember(page, changes, addOnRevision) { page.rows(context).filter { it !is SettingsRow.Info || it.value(context) != null } }

    // The row that gets focus when the page opens is decided once: later
    // changes to the rows must not pull focus back to it.
    val focusRequester = remember { FocusRequester() }
    val target = remember(page) {
        val initial = page.rows(context).filter { it !is SettingsRow.Info || it.value(context) != null }
        initial.indexOfFirst { it is SettingsRow.Go && it.to == focusedChildRoute }.takeIf { it >= 0 }
            ?: initial.indexOfFirst { it is SettingsRow.Option && it.selected(context) && it.enabled(context) }.takeIf { it >= 0 }
            ?: initial.indexOfFirst { it.isFocusable(context) }
    }
    val locked = rows.any {
        (it is SettingsRow.Toggle && !it.setting.canWrite(context)) || (it is SettingsRow.Option && !it.enabled(context))
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(SettingsRowSpacing),
        modifier = modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
    ) {
        rows.forEachIndexed { index, row ->
            val focus = if (index == target) Modifier.settingsInitialFocus(focusRequester) else Modifier
            when (row) {
                is SettingsRow.Heading -> Text(
                    text = row.text.uppercase(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = SettingsRowHorizontalPadding, top = 12.dp),
                )
                is SettingsRow.Note -> Text(
                    text = row.text,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = SettingsRowHorizontalPadding, vertical = 4.dp),
                )
                is SettingsRow.Go -> SettingsCategoryRow(
                    text = row.title,
                    value = row.value?.invoke(context),
                    onClick = { onNavigate(row.to) },
                    modifier = focus,
                    description = row.description,
                )
                is SettingsRow.Info -> SettingsInfoRow(text = row.title, value = row.value(context).orEmpty())
                is SettingsRow.Toggle -> SettingsToggleRow(
                    text = row.title,
                    checked = row.setting.read(context) == true,
                    onCheckedChange = {
                        row.setting.write(context, it)
                        changes++
                    },
                    modifier = focus,
                    description = row.description,
                    enabled = row.setting.canWrite(context),
                )
                is SettingsRow.Action -> SettingsActionRow(
                    text = row.title,
                    onClick = {
                        if (row.confirmation != null) {
                            asking = row
                        } else {
                            row.run(context)
                            changes++
                        }
                    },
                    modifier = focus,
                    description = row.description,
                    enabled = row.enabled(context),
                )
                is SettingsRow.Screen -> SettingsActionRow(
                    text = row.title,
                    onClick = { showing = row },
                    modifier = focus,
                    description = row.description,
                )
                is SettingsRow.Option -> SettingsSelectionRow(
                    text = row.title,
                    selected = row.selected(context),
                    onClick = {
                        row.pick(context)
                        changes++
                        if (page.closesOnPick) onBack()
                    },
                    modifier = focus,
                    description = row.description,
                    enabled = row.enabled(context),
                )
            }
        }
        showing?.let { screen -> screen.content { showing = null } }
        asking?.let { action ->
            SettingsConfirmPrompt(
                title = action.title,
                message = action.confirmation.orEmpty(),
                confirmText = action.title,
                onConfirm = {
                    asking = null
                    action.run(context)
                    changes++
                },
                onCancel = { asking = null },
            )
        }
        if (locked) {
            Text(
                text = LockedNote,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = SettingsRowHorizontalPadding, vertical = 4.dp),
            )
        }
    }
}

private fun SettingsRow.isFocusable(context: Context): Boolean = when (this) {
    is SettingsRow.Go -> true
    is SettingsRow.Toggle -> setting.canWrite(context)
    is SettingsRow.Action -> enabled(context)
    is SettingsRow.Screen -> true
    is SettingsRow.Option -> enabled(context)
    else -> false
}
