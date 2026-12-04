// Seite "Gelernter Finger-Versatz": je Haltung und Taste Anzahl Tipps, Versatz (Stufe 1), Streuung und je Taste davor; löschen.
// WHY: Debug-Ansicht, ob und was gelernt wurde (Vorgabe Martin); Text aus DecisionLogText (eine Quelle, testbar).
package io.github.martin27222.mboard.settings

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.R
import helium314.keyboard.settings.SearchScreen
import helium314.keyboard.settings.dialogs.ConfirmationDialog
import io.github.martin27222.mboard.MBoardBridge
import io.github.martin27222.mboard.core.DecisionLogText
import io.github.martin27222.mboard.core.MBoardCore
import io.github.martin27222.mboard.core.Posture

/** Eine Zeile der Liste: Überschrift (Haltung, Hinweis), Taste oder Taste davor ([indented]); [key] für die Suche. */
private data class FingerRowText(val text: String, val isHeader: Boolean, val key: Char? = null, val indented: Boolean = false)

@Composable
fun FingerOffsetScreen(onClickBack: () -> Unit) {
    val core: MBoardCore? = rememberLoadedCore()
    var version by remember { mutableIntStateOf(0) }
    var showDelete by remember { mutableStateOf(false) }
    val headers: Map<Posture, String> = mapOf(
        Posture.PORTRAIT to stringResource(R.string.mboard_fingers_portrait),
        Posture.LANDSCAPE to stringResource(R.string.mboard_fingers_landscape),
    )
    val noLayout: String = stringResource(R.string.mboard_fingers_no_layout)
    val rows: List<FingerRowText> = remember(core, version) {
        // WHY Tastenlage der Tastatur: Stufe 2 (Nachbarn der Taste davor) braucht sie; fehlt sie, zeigt "wirkt" nur Stufe 1 und 3
        val keys = MBoardBridge.lastKeyCentres()
        val byPosture: List<FingerRowText> = if (core == null) emptyList() else Posture.entries.flatMap { posture ->
            val lines: List<FingerRowText> = core.fingers.summary(posture, keys, core.config).flatMap { summary ->
                listOf(FingerRowText(DecisionLogText.fingerSummary(summary), isHeader = false, key = summary.key)) +
                    summary.prevs.map { FingerRowText(DecisionLogText.fingerPrev(it), isHeader = false, key = summary.key, indented = true) }
            }
            if (lines.isEmpty()) emptyList() else listOf(FingerRowText(headers.getValue(posture), isHeader = true)) + lines
        }
        if (byPosture.isNotEmpty() && keys.isEmpty()) listOf(FingerRowText(noLayout, isHeader = true)) + byPosture else byPosture
    }
    val menu: List<Pair<String, () -> Unit>> = listOf(Pair(stringResource(R.string.mboard_fingers_delete)) { showDelete = true })
    val emptyText: String = stringResource(R.string.mboard_fingers_empty)
    // WHY nur bei leerer Liste: SearchScreen zeigt content statt der Liste, solange nicht gesucht wird
    val emptyContent: (@Composable ColumnScope.() -> Unit)? =
        if (rows.isEmpty()) { { Text(emptyText, Modifier.padding(16.dp)) } } else null
    SearchScreen(
        onClickBack = onClickBack,
        title = { Text(stringResource(R.string.mboard_fingers)) },
        filteredItems = { term -> rows.filter { row -> row.isHeader || row.key?.toString().orEmpty().startsWith(term, ignoreCase = true) } },
        itemContent = { row ->
            Text(
                row.text,
                Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp, start = if (row.indented) 32.dp else 16.dp, end = 16.dp),
                style = when {
                    row.isHeader -> MaterialTheme.typography.titleSmall
                    row.indented -> MaterialTheme.typography.bodySmall
                    else -> MaterialTheme.typography.bodyMedium
                },
            )
        },
        menu = menu,
        content = emptyContent,
    )
    if (showDelete) {
        ConfirmationDialog(
            onDismissRequest = { showDelete = false },
            onConfirmed = {
                core?.clearFingerOffsets()
                version++
            },
            content = { Text(stringResource(R.string.mboard_fingers_delete_confirm)) },
        )
    }
}
