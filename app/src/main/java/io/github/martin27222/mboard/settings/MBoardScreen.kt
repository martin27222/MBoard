// Hauptseite der eigenen Einstellungen: Bausteine an/aus, Daten-Seiten, alle Zahlen, Messung.
// Exports: MBoardScreen.  Dependencies: MBoardPrefs, MBoardBridge, Einstellungs-Bausteine des Originals.
// WHY jede Änderung ruft refreshConfig: der Kern liest Einstellungen nur dort (eine Quelle), Wirkung sofort.
package io.github.martin27222.mboard.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.NextScreenIcon
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.Setting
import helium314.keyboard.settings.SettingsDestination
import helium314.keyboard.settings.dialogs.ConfirmationDialog
import helium314.keyboard.settings.preferences.ListPreference
import helium314.keyboard.settings.preferences.Preference
import helium314.keyboard.settings.preferences.PreferenceCategory
import helium314.keyboard.settings.preferences.SwitchPreference
import io.github.martin27222.mboard.MBoardBridge
import io.github.martin27222.mboard.MBoardPrefs
import io.github.martin27222.mboard.core.CoreConfig
import io.github.martin27222.mboard.core.LanguageTracker
import io.github.martin27222.mboard.core.MBoardCore
import io.github.martin27222.mboard.core.Posture
import io.github.martin27222.mboard.core.RevertTrail
import io.github.martin27222.mboard.core.ScoreScale
import io.github.martin27222.mboard.core.ScoringModel
import io.github.martin27222.mboard.core.Stats
import kotlin.math.roundToInt

@Composable
fun MBoardScreen(onClickBack: () -> Unit) {
    val context = LocalContext.current
    val core: MBoardCore? = rememberLoadedCore()
    val defaults = MBoardPrefs.DEFAULTS
    val refresh: () -> Unit = { MBoardBridge.refreshConfig(context) }
    SearchSettingsScreen(
        onClickBack = onClickBack,
        title = stringResource(R.string.mboard_title),
        settings = emptyList(),
    ) {
        Scaffold(contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) { innerPadding ->
            Column(Modifier.verticalScroll(rememberScrollState()).then(Modifier.padding(innerPadding))) {
                PreferenceCategory(stringResource(R.string.mboard_category_blocks))
                SwitchPreference(
                    name = stringResource(R.string.mboard_shortcuts_enabled),
                    key = MBoardPrefs.SHORTCUTS_ENABLED,
                    default = defaults.shortcutsEnabled,
                    description = stringResource(R.string.mboard_shortcuts_enabled_summary),
                    onCheckedChange = { refresh() },
                )
                SwitchPreference(
                    name = stringResource(R.string.mboard_learning_enabled),
                    key = MBoardPrefs.LEARNING_ENABLED,
                    default = defaults.learningEnabled,
                    description = stringResource(R.string.mboard_learning_enabled_summary),
                    onCheckedChange = { refresh() },
                )
                SwitchPreference(
                    name = stringResource(R.string.mboard_scoring_enabled),
                    key = MBoardPrefs.SCORING_ENABLED,
                    default = defaults.scoringEnabled,
                    description = stringResource(R.string.mboard_scoring_enabled_summary),
                    onCheckedChange = { refresh() },
                )
                ListPreference(
                    setting = Setting(context, MBoardPrefs.SCORING_MODEL, R.string.mboard_scoring_model) {},
                    items = listOf(
                        stringResource(R.string.mboard_scoring_model_probability) to ScoringModel.PROBABILITY.name,
                        stringResource(R.string.mboard_scoring_model_points) to ScoringModel.POINTS.name,
                    ),
                    default = defaults.scoringModel.name,
                    description = stringResource(R.string.mboard_scoring_model_summary),
                    onChanged = { refresh() },
                )
                Preference(
                    name = stringResource(R.string.mboard_probability_title),
                    description = stringResource(R.string.mboard_probability_entry_summary),
                    onClick = { SettingsDestination.navigateTo(MBoardDestination.Probability) },
                ) { NextScreenIcon() }
                SwitchPreference(
                    name = stringResource(R.string.mboard_language_enabled),
                    key = MBoardPrefs.LANGUAGE_ENABLED,
                    default = defaults.languageEnabled,
                    description = stringResource(R.string.mboard_language_enabled_summary),
                    onCheckedChange = { refresh() },
                )
                SwitchPreference(
                    name = stringResource(R.string.mboard_pairs_enabled),
                    key = MBoardPrefs.PAIRS_ENABLED,
                    default = defaults.pairsEnabled,
                    description = stringResource(R.string.mboard_pairs_enabled_summary),
                    onCheckedChange = { refresh() },
                )
                SwitchPreference(
                    name = stringResource(R.string.mboard_typos_enabled),
                    key = MBoardPrefs.TYPOS_ENABLED,
                    default = defaults.typosEnabled,
                    description = stringResource(R.string.mboard_typos_enabled_summary),
                    onCheckedChange = { refresh() },
                )
                SwitchPreference(
                    name = stringResource(R.string.mboard_touch_enabled),
                    key = MBoardPrefs.TOUCH_ENABLED,
                    default = defaults.touchEnabled,
                    description = stringResource(R.string.mboard_touch_enabled_summary),
                    onCheckedChange = { refresh() },
                )
                SwitchPreference(
                    name = stringResource(R.string.mboard_finger_enabled),
                    key = MBoardPrefs.FINGER_ENABLED,
                    default = defaults.fingerOffsetEnabled,
                    description = stringResource(R.string.mboard_finger_enabled_summary),
                    onCheckedChange = { refresh() },
                )
                SwitchPreference(
                    name = stringResource(R.string.mboard_capitalize_sentence_start),
                    key = MBoardPrefs.CAPITALIZE_SENTENCE_START,
                    default = defaults.capitalizeSentenceStart,
                    description = stringResource(R.string.mboard_capitalize_sentence_start_summary),
                    onCheckedChange = { refresh() },
                )
                SwitchPreference(
                    name = stringResource(R.string.mboard_learn_sentence_start),
                    key = MBoardPrefs.LEARN_SENTENCE_START,
                    default = defaults.learnSentenceStart,
                    description = stringResource(R.string.mboard_learn_sentence_start_summary),
                    onCheckedChange = { refresh() },
                )
                SwitchPreference(
                    name = stringResource(R.string.mboard_revert_older_enabled),
                    key = MBoardPrefs.REVERT_OLDER_ENABLED,
                    default = defaults.revertOlderEnabled,
                    description = stringResource(R.string.mboard_revert_older_enabled_summary),
                    onCheckedChange = { refresh() },
                )
                NumberPreference(stringResource(R.string.mboard_revert_older_words), MBoardPrefs.REVERT_OLDER_WORDS,
                    defaults.revertOlderWords.toDouble(), 1.0..RevertTrail.LIMIT.toDouble(),
                    stringResource(R.string.mboard_revert_older_words_summary), onChanged = refresh)

                PreferenceCategory(stringResource(R.string.mboard_category_data))
                DataLink(R.string.mboard_shortcuts, core?.shortcuts?.snapshot()?.size, MBoardDestination.Shortcuts)
                DataLink(R.string.mboard_words, core?.words?.size, MBoardDestination.Words)
                Preference(
                    name = stringResource(R.string.mboard_pairs),
                    description = if (core == null) stringResource(R.string.mboard_loading)
                        else stringResource(R.string.mboard_pairs_summary, core.pairs.size),
                    onClick = {},
                )
                Preference(
                    name = stringResource(R.string.mboard_typos),
                    description = if (core == null) stringResource(R.string.mboard_loading)
                        else stringResource(R.string.mboard_pairs_summary, core.typos.size),
                    onClick = {},
                )
                Preference(
                    name = stringResource(R.string.mboard_fingers),
                    description = if (core == null) stringResource(R.string.mboard_loading) else stringResource(
                        R.string.mboard_fingers_summary,
                        core.fingers.taps(Posture.PORTRAIT).roundToInt(),
                        core.fingers.taps(Posture.LANDSCAPE).roundToInt(),
                    ),
                    onClick = { SettingsDestination.navigateTo(MBoardDestination.Fingers) },
                ) { NextScreenIcon() }
                DataLink(R.string.mboard_app_rules, core?.appRules?.snapshot()?.size, MBoardDestination.AppRules)

                PreferenceCategory(stringResource(R.string.mboard_category_stats))
                StatsPreference(core)

                PreferenceCategory(stringResource(R.string.mboard_category_debug))
                SwitchPreference(
                    name = stringResource(R.string.mboard_decision_log_enabled),
                    key = MBoardPrefs.DECISION_LOG_ENABLED,
                    default = defaults.decisionLogEnabled,
                    description = stringResource(R.string.mboard_decision_log_enabled_summary),
                    onCheckedChange = { refresh() },
                )
                NumberPreference(stringResource(R.string.mboard_decision_log_words), MBoardPrefs.DECISION_LOG_WORDS,
                    defaults.decisionLogWords.toDouble(), 1.0..CoreConfig.MAX_DECISION_LOG_WORDS.toDouble(),
                    stringResource(R.string.mboard_decision_log_words_summary), onChanged = refresh)
                DataLink(R.string.mboard_decision_log, core?.decisionLog?.snapshot()?.size, MBoardDestination.DecisionLog)

                PreferenceCategory(stringResource(R.string.mboard_category_numbers))
                NumberPreference(stringResource(R.string.mboard_unlearn_reach_words), MBoardPrefs.UNLEARN_REACH_WORDS,
                    defaults.unlearnReachWords.toDouble(), 1.0..CoreConfig.MAX_UNLEARN_REACH_WORDS.toDouble(),
                    stringResource(R.string.mboard_unlearn_reach_words_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_points_typed), MBoardPrefs.POINTS_TYPED,
                    defaults.pointsTyped, 0.0..10.0, onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_points_reverted), MBoardPrefs.POINTS_REVERTED,
                    defaults.pointsReverted, 0.0..10.0, onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_points_picked), MBoardPrefs.POINTS_PICKED,
                    defaults.pointsPicked, 0.0..10.0, onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_half_life_days), MBoardPrefs.HALF_LIFE_DAYS,
                    defaults.halfLifeDays, 1.0..3650.0, stringResource(R.string.mboard_half_life_days_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_protect_threshold), MBoardPrefs.PROTECT_THRESHOLD,
                    defaults.protectThreshold, 0.1..100.0, onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_candidate_min_score), MBoardPrefs.CANDIDATE_MIN_SCORE,
                    defaults.candidateMinScore, 0.1..100.0, onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_delete_threshold), MBoardPrefs.DELETE_THRESHOLD,
                    defaults.deleteThreshold, 0.0..1.0, onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_distance_factor), MBoardPrefs.DISTANCE_FACTOR,
                    defaults.distanceFactor, 0.05..0.9, stringResource(R.string.mboard_distance_factor_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_typo_strength), MBoardPrefs.TYPO_STRENGTH,
                    defaults.typoStrength, 0.0..5.0, stringResource(R.string.mboard_typo_strength_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_touch_max_steps), MBoardPrefs.TOUCH_MAX_STEPS,
                    defaults.touchMaxSteps, 1.0..CoreConfig.MAX_TOUCH_STEPS, stringResource(R.string.mboard_touch_max_steps_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_finger_half_taps), MBoardPrefs.FINGER_HALF_TAPS,
                    defaults.fingerHalfTaps, 0.0..CoreConfig.MAX_FINGER_HALF_TAPS, stringResource(R.string.mboard_finger_half_taps_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_finger_max_shift), MBoardPrefs.FINGER_MAX_SHIFT,
                    defaults.fingerMaxShift, 0.0..CoreConfig.MAX_FINGER_SHIFT, stringResource(R.string.mboard_finger_max_shift_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_finger_radius), MBoardPrefs.FINGER_RADIUS,
                    defaults.fingerNeighbourRadius, 0.0..CoreConfig.MAX_FINGER_RADIUS, stringResource(R.string.mboard_finger_radius_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_finger_max_taps), MBoardPrefs.FINGER_MAX_TAPS,
                    defaults.fingerMaxTapsPerKey, CoreConfig.MIN_FINGER_TAPS_PER_KEY..100_000.0, stringResource(R.string.mboard_finger_max_taps_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_letters_per_typo), MBoardPrefs.LETTERS_PER_TYPO,
                    defaults.lettersPerTypo.toDouble(), CoreConfig.MIN_LETTERS_PER_TYPO.toDouble()..CoreConfig.MAX_LETTERS_PER_TYPO.toDouble(),
                    stringResource(R.string.mboard_letters_per_typo_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_own_correction_min_weight), MBoardPrefs.OWN_CORRECTION_MIN_WEIGHT,
                    defaults.ownCorrectionMinWeight, 0.0..100.0, stringResource(R.string.mboard_own_correction_min_weight_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_original_correction_min_weight), MBoardPrefs.ORIGINAL_CORRECTION_MIN_WEIGHT,
                    defaults.originalCorrectionMinWeight, 0.0..1.0, stringResource(R.string.mboard_original_correction_min_weight_summary), onChanged = refresh)
                ListPreference(
                    setting = Setting(context, MBoardPrefs.SCORE_SCALE, R.string.mboard_score_scale) {},
                    items = listOf(
                        stringResource(R.string.mboard_score_scale_linear) to ScoreScale.LINEAR.name,
                        stringResource(R.string.mboard_score_scale_sqrt) to ScoreScale.SQRT.name,
                        stringResource(R.string.mboard_score_scale_log) to ScoreScale.LOG.name,
                    ),
                    default = defaults.scoreScale.name,
                    description = stringResource(R.string.mboard_score_scale_summary),
                    onChanged = { refresh() },
                )
                NumberPreference(stringResource(R.string.mboard_language_window_words), MBoardPrefs.LANGUAGE_WINDOW_WORDS,
                    defaults.languageWindowWords.toDouble(), 1.0..LanguageTracker.LIMIT.toDouble(),
                    stringResource(R.string.mboard_language_window_words_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_language_recency), MBoardPrefs.LANGUAGE_RECENCY,
                    defaults.languageRecency, 0.05..1.0, stringResource(R.string.mboard_language_recency_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_language_floor), MBoardPrefs.LANGUAGE_FLOOR,
                    defaults.languageFloor, 0.0..CoreConfig.MAX_LANGUAGE_FLOOR, stringResource(R.string.mboard_language_floor_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_language_weight), MBoardPrefs.LANGUAGE_WEIGHT,
                    defaults.languageWeight, 0.0..5.0, stringResource(R.string.mboard_language_weight_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_original_suggestions_considered), MBoardPrefs.ORIGINAL_SUGGESTIONS_CONSIDERED,
                    defaults.originalSuggestionsConsidered.toDouble(), 1.0..CoreConfig.MAX_ORIGINAL_SUGGESTIONS.toDouble(),
                    stringResource(R.string.mboard_original_suggestions_considered_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_pair_bonus), MBoardPrefs.PAIR_BONUS,
                    defaults.pairBonus, 0.0..10.0, stringResource(R.string.mboard_pair_bonus_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_max_pairs), MBoardPrefs.MAX_PAIRS,
                    defaults.maxPairs.toDouble(), 0.0..200_000.0, stringResource(R.string.mboard_max_pairs_summary), onChanged = refresh)
            }
        }
    }
}

/** Zeile zu einer Daten-Seite mit Anzahl der Einträge ([count] null = lädt noch). */
@Composable
private fun DataLink(titleId: Int, count: Int?, destination: String) {
    Preference(
        name = stringResource(titleId),
        description = if (count == null) stringResource(R.string.mboard_loading) else stringResource(R.string.mboard_count, count),
        onClick = { SettingsDestination.navigateTo(destination) },
    ) { NextScreenIcon() }
}

/** Maß aus README_MBOARD_CORE.md "Fahrplan": Anteil zurückgenommener Autokorrekturen.  Antippen setzt die Zähler zurück. */
@Composable
private fun StatsPreference(core: MBoardCore?) {
    var showReset by remember { mutableStateOf(false) }
    var version by remember { mutableIntStateOf(0) }
    val corrected: Long = remember(core, version) { core?.stats?.get(Stats.AUTO_CORRECTED) ?: 0L }
    val reverted: Long = remember(core, version) { core?.stats?.get(Stats.REVERTED) ?: 0L }
    val percent: Double = if (corrected == 0L) 0.0 else 100.0 * reverted / corrected
    Preference(
        name = stringResource(R.string.mboard_stats_title),
        description = stringResource(R.string.mboard_stats_summary, corrected, reverted, formatNumber(percent)),
        onClick = { showReset = true },
    )
    if (showReset) {
        ConfirmationDialog(
            onDismissRequest = { showReset = false },
            onConfirmed = {
                core?.stats?.reset()
                version++
            },
            content = { Text(stringResource(R.string.mboard_stats_reset)) },
        )
    }
}
