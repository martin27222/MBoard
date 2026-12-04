// Seite "Entscheidungs-Protokoll": letzte übernommene Wörter mit Entscheidung, Grund und Gewichten; Eintrag/alles kopieren, leeren.
// WHY Text aus DecisionLogText: Liste und Zwischenablage zeigen exakt dasselbe.
package io.github.martin27222.mboard.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import helium314.keyboard.latin.R
import helium314.keyboard.settings.SearchScreen
import io.github.martin27222.mboard.core.DecisionLogText
import io.github.martin27222.mboard.core.LogEntry
import io.github.martin27222.mboard.core.MBoardCore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun timeText(timeMs: Long): String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(timeMs))

// WHY Konstante statt ClipDescription.EXTRA_IS_SENSITIVE: Feld erst ab API 33, Schlüssel wirkt aber schon vorher (HeliBoard liest ihn ab API 24).
private const val EXTRA_IS_SENSITIVE: String = "android.content.extra.IS_SENSITIVE"

/** Legt [text] als sensibel markiert in die Zwischenablage.  WHY sensibel: Protokoll enthält Getipptes → Android 13+ zeigt keine Vorschau, Zwischenablage-Verlauf maskiert es. */
private fun copyToClipboard(context: Context, text: String, toastRes: Int) {
    val clipboard: ClipboardManager = ContextCompat.getSystemService(context, ClipboardManager::class.java)
        ?: error("ClipboardManager not available")
    val clip: ClipData = ClipData.newPlainText("MBoard decision log", text)
    // WHY ab N: ClipDescription.setExtras gibt es erst ab API 24
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
        clip.description.extras = PersistableBundle().apply { putBoolean(EXTRA_IS_SENSITIVE, true) }
    }
    clipboard.setPrimaryClip(clip)
    Toast.makeText(context, toastRes, Toast.LENGTH_SHORT).show()
}

@Composable
fun DecisionLogScreen(onClickBack: () -> Unit) {
    val context: Context = LocalContext.current
    val core: MBoardCore? = rememberLoadedCore()
    var version by remember { mutableIntStateOf(0) }
    val entries: List<LogEntry> = remember(core, version) { core?.decisionLog?.snapshot() ?: emptyList() }
    val menu: List<Pair<String, () -> Unit>> = listOf(
        Pair(stringResource(R.string.mboard_decision_log_copy)) {
            copyToClipboard(context, DecisionLogText.all(entries, ::timeText), R.string.mboard_decision_log_copied)
        },
        Pair(stringResource(R.string.mboard_decision_log_clear)) {
            core?.decisionLog?.clear()
            version++
        },
    )
    val emptyText: String = stringResource(R.string.mboard_decision_log_empty)
    // WHY nur bei leerer Liste: SearchScreen zeigt content statt der Liste, solange nicht gesucht wird
    val emptyContent: (@Composable ColumnScope.() -> Unit)? =
        if (entries.isEmpty()) { { Text(emptyText, Modifier.padding(16.dp)) } } else null
    SearchScreen(
        onClickBack = onClickBack,
        title = {
            Column {
                Text(stringResource(R.string.mboard_decision_log))
                Text(stringResource(R.string.mboard_decision_log_hint), style = MaterialTheme.typography.bodySmall)
            }
        },
        filteredItems = { term -> entries.filter { it.input.typed.contains(term, true) || it.committed.contains(term, true) } },
        itemContent = { entry ->
            Column(
                Modifier.fillMaxWidth()
                    .combinedClickable(
                        onClick = {},
                        onLongClick = {
                            copyToClipboard(context, DecisionLogText.entryText(entry, timeText(entry.timeMs)), R.string.mboard_decision_log_entry_copied)
                        },
                    )
                    .padding(vertical = 6.dp, horizontal = 16.dp)
            ) {
                Text(DecisionLogText.title(entry, timeText(entry.timeMs)), style = MaterialTheme.typography.bodyLarge)
                Text(
                    DecisionLogText.details(entry).joinToString("\n"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        menu = menu,
        content = emptyContent,
    )
}
