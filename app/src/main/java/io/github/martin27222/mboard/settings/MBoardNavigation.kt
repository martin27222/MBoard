// Navigation der eigenen Einstellungs-Seiten.
// Exports: MBoardDestination, mboardDestinations (Anschlussstelle in SettingsNavHost), MBoardMainEntry (Anschlussstelle in MainSettingsScreen).
// Dependencies: SettingsDestination/Preference des Originals.
// WHY navigateTo des Originals: Hauptseite braucht so keinen neuen Parameter -> je Originaldatei nur eine eingefügte Zeile.
package io.github.martin27222.mboard.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.NextScreenIcon
import helium314.keyboard.settings.SettingsDestination
import helium314.keyboard.settings.preferences.Preference

object MBoardDestination {
    const val Main: String = "mboard"
    const val Shortcuts: String = "mboard_shortcuts"
    const val Words: String = "mboard_words"
    const val AppRules: String = "mboard_app_rules"
    const val DecisionLog: String = "mboard_decision_log"
    const val Fingers: String = "mboard_fingers"
    const val Probability: String = "mboard_probability"
}

fun NavGraphBuilder.mboardDestinations(goBack: () -> Unit) {
    composable(MBoardDestination.Main) { MBoardScreen(onClickBack = goBack) }
    composable(MBoardDestination.Shortcuts) { ShortcutsScreen(onClickBack = goBack) }
    composable(MBoardDestination.Words) { WordsScreen(onClickBack = goBack) }
    composable(MBoardDestination.AppRules) { AppRulesScreen(onClickBack = goBack) }
    composable(MBoardDestination.DecisionLog) { DecisionLogScreen(onClickBack = goBack) }
    composable(MBoardDestination.Fingers) { FingerOffsetScreen(onClickBack = goBack) }
    composable(MBoardDestination.Probability) { ProbabilityScreen(onClickBack = goBack) }
}

@Composable
fun MBoardMainEntry() {
    Preference(
        name = stringResource(R.string.mboard_title),
        description = stringResource(R.string.mboard_main_entry_summary),
        onClick = { SettingsDestination.navigateTo(MBoardDestination.Main) },
        icon = R.drawable.ic_settings_correction
    ) { NextScreenIcon() }
}
