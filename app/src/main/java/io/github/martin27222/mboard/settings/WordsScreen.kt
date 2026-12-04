// Seite "Gelernte Wörter" (Baustein B): Wörter mit aktuellem Score und Schutzdauer; einzeln oder alle löschen,
// Gelerntes der letzten Stunde / von heute zurücknehmen.
// Exports: WordsScreen.  Dependencies: WordStore/Decay/CoreConfig (mboard-core), SearchScreen/Dialog des Originals.
// WHY Score wird beim Anzeigen berechnet: gespeichert ist (Score, Zeitpunkt); der aktuelle Wert ergibt sich aus der Halbwertszeit.
package io.github.martin27222.mboard.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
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
import io.github.martin27222.mboard.core.CoreConfig
import io.github.martin27222.mboard.core.Decay
import io.github.martin27222.mboard.core.MBoardCore
import java.util.Calendar

/** Ein gelerntes Wort mit Score zum Anzeigezeitpunkt. */
private data class ScoredWord(val word: String, val score: Double, val protectedDays: Int)

private fun scoredWords(core: MBoardCore, nowMs: Long): List<ScoredWord> {
    val config: CoreConfig = core.config
    return core.words.snapshot()
        .map { entry ->
            val score: Double = Decay.scoreAt(entry, nowMs, config.halfLifeDays)
            ScoredWord(entry.word, score, Decay.daysAbove(score, config.protectThreshold, config.halfLifeDays).toInt())
        }
        .sortedByDescending { it.score }
}

/** Zeitraum, dessen Gelerntes zurückgenommen wird; [sinceMs] liefert den Beginn zum Zeitpunkt des Bestätigens. */
private enum class UndoRange(val menuId: Int, val confirmId: Int, val sinceMs: (nowMs: Long) -> Long) {
    LAST_HOUR(R.string.mboard_words_undo_hour, R.string.mboard_words_undo_hour_confirm, { nowMs -> nowMs - 3_600_000L }),
    TODAY(R.string.mboard_words_undo_today, R.string.mboard_words_undo_today_confirm, { nowMs -> startOfDay(nowMs) }),
}

/** 0 Uhr des Tages von [nowMs] in der Zeitzone des Geräts. */
private fun startOfDay(nowMs: Long): Long = Calendar.getInstance().apply {
    timeInMillis = nowMs
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

@Composable
fun WordsScreen(onClickBack: () -> Unit) {
    val core: MBoardCore? = rememberLoadedCore()
    var version by remember { mutableIntStateOf(0) }
    var selected: ScoredWord? by remember { mutableStateOf(null) }
    var showDeleteAll by remember { mutableStateOf(false) }
    var undoRange: UndoRange? by remember { mutableStateOf(null) }
    // einmal je Stand berechnet, nicht je Suchbuchstabe
    val words: List<ScoredWord> = remember(core, version) {
        if (core == null) emptyList() else scoredWords(core, System.currentTimeMillis())
    }
    val undoItems: List<Pair<String, () -> Unit>> = UndoRange.entries.map { range ->
        Pair<String, () -> Unit>(stringResource(range.menuId)) { undoRange = range }
    }
    val deleteAllItem: Pair<String, () -> Unit> = Pair(stringResource(R.string.mboard_words_delete_all)) { showDeleteAll = true }
    val menu: List<Pair<String, () -> Unit>> = undoItems + deleteAllItem
    SearchScreen(
        onClickBack = onClickBack,
        title = { Text(stringResource(R.string.mboard_words)) },
        filteredItems = { term -> words.filter { it.word.contains(term, true) } },
        itemContent = { item ->
            Column(
                Modifier.fillMaxWidth().clickable { selected = item }.padding(vertical = 6.dp, horizontal = 16.dp)
            ) {
                Text(item.word, style = MaterialTheme.typography.bodyLarge)
                val protection: String =
                    if (item.protectedDays > 0) stringResource(R.string.mboard_word_protected, item.protectedDays)
                    else stringResource(R.string.mboard_word_unprotected)
                Text(
                    stringResource(R.string.mboard_word_score, formatNumber(item.score)) + "  |  " + protection,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        menu = menu,
    )
    val current: ScoredWord? = selected
    if (current != null) {
        ConfirmationDialog(
            onDismissRequest = { selected = null },
            onConfirmed = {
                core?.removeWord(current.word)
                version++
            },
            confirmButtonText = stringResource(R.string.delete),
            content = { Text(stringResource(R.string.mboard_word_delete, current.word)) },
        )
    }
    if (showDeleteAll) {
        ConfirmationDialog(
            onDismissRequest = { showDeleteAll = false },
            onConfirmed = {
                core?.clearWords()
                version++
            },
            confirmButtonText = stringResource(R.string.delete),
            content = { Text(stringResource(R.string.mboard_words_delete_all_confirm, words.size, core?.pairs?.size ?: 0)) },
        )
    }
    val range: UndoRange? = undoRange
    if (range != null) {
        ConfirmationDialog(
            onDismissRequest = { undoRange = null },
            onConfirmed = {
                val nowMs: Long = System.currentTimeMillis()
                core?.undoLearningSince(range.sinceMs(nowMs), nowMs)
                version++
            },
            content = { Text(stringResource(range.confirmId)) },
        )
    }
}
