// Gemeinsame Bausteine der eigenen Einstellungs-Seiten: geladener Kern, Zahlenformat, Zahlen-Einstellung.
// Exports: rememberLoadedCore, formatNumber, NumberPreference.  Dependencies: MBoardBridge, MBoardPrefs, Dialoge des Originals.
// WHY Zahl als Text-Eingabe statt Schieberegler: exakte Werte wie 1,5 (Regler liefert 1,4999 …).
package io.github.martin27222.mboard.settings

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.core.content.edit
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.dialogs.TextInputDialog
import helium314.keyboard.settings.preferences.Preference
import io.github.martin27222.mboard.MBoardBridge
import io.github.martin27222.mboard.MBoardPrefs
import io.github.martin27222.mboard.core.MBoardCore
import java.text.DecimalFormat

/** Kern der Bewertungsschicht; null, solange die Datenbank lädt.  Stößt das Laden an, falls die Tastatur noch nicht lief. */
@Composable
fun rememberLoadedCore(): MBoardCore? {
    val context = LocalContext.current
    LaunchedEffect(Unit) { MBoardBridge.ensureLoaded(context) }
    val core: MBoardCore? by MBoardBridge.core.collectAsState()
    return core
}

/** Höchstens 2 Nachkommastellen, Dezimalzeichen der Systemsprache. */
fun formatNumber(value: Double): String = DecimalFormat("0.##").format(value)

/** Zahl-Einstellung mit Text-Eingabe.  Speichert als Text unter [key]; [onChanged] nach jeder Änderung. */
@Composable
fun NumberPreference(
    name: String,
    key: String,
    default: Double,
    range: ClosedFloatingPointRange<Double>,
    description: String? = null,
    onChanged: () -> Unit,
) {
    val prefs = LocalContext.current.prefs()
    var showDialog by rememberSaveable { mutableStateOf(false) }
    var value by remember { mutableStateOf(MBoardPrefs.number(prefs, key, default)) }
    Preference(name = name, onClick = { showDialog = true }, description = description) {
        Text(formatNumber(value))
    }
    if (showDialog) {
        TextInputDialog(
            onDismissRequest = { showDialog = false },
            onConfirmed = { text ->
                val parsed: Double = MBoardPrefs.parseNumber(text) ?: return@TextInputDialog
                prefs.edit { putString(key, parsed.toString()) }
                value = parsed
                onChanged()
            },
            title = { Text(name) },
            description = { Text(stringResource(R.string.mboard_number_range, formatNumber(range.start), formatNumber(range.endInclusive))) },
            initialText = formatNumber(value),
            keyboardType = KeyboardType.Decimal,
            checkTextValid = { text -> MBoardPrefs.parseNumber(text)?.let { it in range } == true },
            neutralButtonText = stringResource(R.string.button_default),
            onNeutral = {
                prefs.edit { remove(key) }
                value = default
                onChanged()
            },
        )
    }
}
