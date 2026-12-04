// Seite "Kürzel bearbeiten" (Baustein A): Liste, Hinzufügen, Ändern, Löschen.
// Exports: ShortcutsScreen.  Dependencies: ShortcutTable (mboard-core), SearchScreen/Dialog des Originals.
// WHY version-Zähler: die Tabelle im Kern ist kein Compose-Zustand; nach jeder Änderung wird die Liste neu gelesen.
package io.github.martin27222.mboard.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.R
import helium314.keyboard.settings.SearchScreen
import helium314.keyboard.settings.dialogs.ThreeButtonAlertDialog
import io.github.martin27222.mboard.core.MBoardCore
import io.github.martin27222.mboard.core.ShortcutTable

/** Ein Kürzel in der Liste; [key] leer = neuer Eintrag. */
private data class Shortcut(val key: String, val target: String)

@Composable
fun ShortcutsScreen(onClickBack: () -> Unit) {
    val core: MBoardCore? = rememberLoadedCore()
    var version by remember { mutableIntStateOf(0) }
    var selected: Shortcut? by remember { mutableStateOf(null) }
    val shortcuts: List<Shortcut> = remember(core, version) {
        (core?.shortcuts?.snapshot() ?: emptyMap()).map { Shortcut(it.key, it.value) }.sortedBy { it.key.lowercase() }
    }
    SearchScreen(
        onClickBack = onClickBack,
        title = { Text(stringResource(R.string.mboard_shortcuts)) },
        filteredItems = { term -> shortcuts.filter { it.key.contains(term, true) || it.target.contains(term, true) } },
        itemContent = { item ->
            Column(
                Modifier.fillMaxWidth().clickable { selected = item }.padding(vertical = 6.dp, horizontal = 16.dp)
            ) {
                Text(item.key, style = MaterialTheme.typography.bodyLarge)
                Text(
                    item.target,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    )
    val current: Shortcut? = selected
    if (current != null && core != null) {
        EditShortcutDialog(current, core.shortcuts, onChanged = { version++ }, onDismissRequest = { selected = null })
    }
    ExtendedFloatingActionButton(
        onClick = { selected = Shortcut("", "") },
        text = { Text(stringResource(R.string.mboard_shortcut_add)) },
        icon = { Icon(painter = painterResource(R.drawable.ic_plus), stringResource(R.string.mboard_shortcut_add)) },
        modifier = Modifier.wrapContentSize(Alignment.BottomEnd).padding(all = 12.dp)
            .then(Modifier.safeDrawingPadding())
    )
}

@Composable
private fun EditShortcutDialog(original: Shortcut, table: ShortcutTable, onChanged: () -> Unit, onDismissRequest: () -> Unit) {
    var key by remember { mutableStateOf(original.key) }
    var target by remember { mutableStateOf(original.target) }
    val isNew: Boolean = original.key.isEmpty()
    val keyTaken: Boolean = key != original.key && table.snapshot().containsKey(key)
    ThreeButtonAlertDialog(
        onDismissRequest = onDismissRequest,
        onConfirmed = {
            if (!isNew && key != original.key) table.remove(original.key)
            table.put(key, target)
            onChanged()
        },
        checkOk = { ShortcutTable.isValidKey(key) && target.isNotEmpty() && !keyTaken },
        confirmButtonText = stringResource(R.string.save),
        neutralButtonText = if (isNew) null else stringResource(R.string.delete),
        onNeutral = {
            table.remove(original.key)
            onChanged()
            onDismissRequest()
        },
        title = { Text(stringResource(R.string.mboard_shortcut_edit)) },
        scrollContent = true,
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextField(
                    value = key,
                    onValueChange = { key = it.trim() },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = keyTaken,
                    label = { Text(stringResource(if (keyTaken) R.string.mboard_shortcut_exists else R.string.mboard_shortcut_key)) },
                )
                TextField(
                    value = target,
                    onValueChange = { target = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    label = { Text(stringResource(R.string.mboard_shortcut_target)) },
                )
            }
        }
    )
}
