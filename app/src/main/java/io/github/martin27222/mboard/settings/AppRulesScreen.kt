// Seite "Ausnahmen je App": je App nicht lernen, nicht korrigieren oder beides.
// Exports: AppRulesScreen.  Dependencies: AppRules/AppMode (mboard-core), PackageManager, SearchScreen/Dialoge des Originals.
// WHY nur Apps mit Startsymbol: genau diese darf die App laut Manifest (<queries>) sehen; kein Zusatzrecht nötig.
package io.github.martin27222.mboard.settings

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.R
import helium314.keyboard.settings.SearchScreen
import helium314.keyboard.settings.dialogs.ListPickerDialog
import io.github.martin27222.mboard.core.AppMode
import io.github.martin27222.mboard.core.MBoardCore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Eine installierte App; [label] = Name im Startbildschirm. */
private data class AppInfo(val packageName: String, val label: String)

/** Eine Ausnahme in der Liste. */
private data class AppRule(val app: AppInfo, val mode: AppMode)

@Suppress("DEPRECATION") // queryIntentActivities(Intent, Int): die neue Variante gibt es erst ab Android 13
private fun launcherApps(context: Context): List<AppInfo> {
    val packageManager = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return packageManager.queryIntentActivities(intent, 0)
        .map { AppInfo(it.activityInfo.packageName, it.loadLabel(packageManager).toString()) }
        .distinctBy { it.packageName }
        .sortedBy { it.label.lowercase() }
}

private fun modeTextId(mode: AppMode): Int = when (mode) {
    AppMode.NORMAL -> R.string.mboard_app_mode_normal
    AppMode.NO_LEARN -> R.string.mboard_app_mode_no_learn
    AppMode.NO_CORRECT -> R.string.mboard_app_mode_no_correct
    AppMode.NO_LEARN_NO_CORRECT -> R.string.mboard_app_mode_both
}

@Composable
fun AppRulesScreen(onClickBack: () -> Unit) {
    val context = LocalContext.current
    val core: MBoardCore? = rememberLoadedCore()
    var version by remember { mutableIntStateOf(0) }
    var showAppPicker by remember { mutableStateOf(false) }
    var selected: AppInfo? by remember { mutableStateOf(null) }
    // Namen laden dauert spürbar -> nicht im UI-Thread
    val apps: List<AppInfo> by produceState(emptyList<AppInfo>()) {
        value = withContext(Dispatchers.IO) { launcherApps(context) }
    }
    val rules: List<AppRule> = remember(core, version, apps) {
        (core?.appRules?.snapshot() ?: emptyMap()).map { (packageName, mode) ->
            // App ohne Startsymbol oder deinstalliert: Paketname als Name
            AppRule(apps.firstOrNull { it.packageName == packageName } ?: AppInfo(packageName, packageName), mode)
        }.sortedBy { it.app.label.lowercase() }
    }
    SearchScreen(
        onClickBack = onClickBack,
        title = {
            Column {
                Text(stringResource(R.string.mboard_app_rules))
                Text(
                    stringResource(R.string.mboard_app_rules_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        filteredItems = { term ->
            rules.filter { it.app.label.contains(term, true) || it.app.packageName.contains(term, true) }
        },
        itemContent = { item ->
            Column(
                Modifier.fillMaxWidth().clickable { selected = item.app }.padding(vertical = 6.dp, horizontal = 16.dp)
            ) {
                Text(item.app.label, style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(modeTextId(item.mode)) + "  |  " + item.app.packageName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    )
    if (showAppPicker) {
        ListPickerDialog(
            onDismissRequest = { showAppPicker = false },
            items = apps,
            onItemSelected = { selected = it },
            title = { Text(stringResource(R.string.mboard_app_pick)) },
            getItemName = { it.label },
            showRadioButtons = false,
        )
    }
    val current: AppInfo? = selected
    if (current != null && core != null) {
        ListPickerDialog(
            onDismissRequest = { selected = null },
            items = AppMode.entries.toList(),
            onItemSelected = { mode ->
                core.appRules.set(current.packageName, mode)
                version++
            },
            title = { Text(current.label) },
            selectedItem = core.appRules.modeFor(current.packageName),
            getItemName = { stringResource(modeTextId(it)) },
        )
    }
    ExtendedFloatingActionButton(
        onClick = { showAppPicker = true },
        text = { Text(stringResource(R.string.mboard_app_add)) },
        icon = { Icon(painter = painterResource(R.drawable.ic_plus), stringResource(R.string.mboard_app_add)) },
        modifier = Modifier.wrapContentSize(Alignment.BottomEnd).padding(all = 12.dp)
            .then(Modifier.safeDrawingPadding())
    )
}
