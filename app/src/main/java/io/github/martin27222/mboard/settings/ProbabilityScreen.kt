// Seite "Wahrscheinlichkeitsmodell": Startwerte (README_MBOARD_MODELL.md "Startwerte") und Umrechnung je Wörterbuch-Sprache.
// WHY eigene Seite: die Werte gelten nur für ein Modell; die Hauptseite bleibt beim Punkte-Modell übersichtlich.
// WHY Sprachen = aktive Tastatur-Sprachen + Sprachen mit Startwert: je genutztem Wörterbuch einstellbar (Vorgabe Martin), HU mit Rang-Skala vorbelegt.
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.locale
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.Setting
import helium314.keyboard.settings.preferences.ListPreference
import helium314.keyboard.settings.preferences.PreferenceCategory
import io.github.martin27222.mboard.MBoardBridge
import io.github.martin27222.mboard.MBoardPrefs
import io.github.martin27222.mboard.core.DictScale
import io.github.martin27222.mboard.core.DictScaleKind
import io.github.martin27222.mboard.core.ProbabilityConfig

@Composable
fun ProbabilityScreen(onClickBack: () -> Unit) {
    val context = LocalContext.current
    val d: ProbabilityConfig = MBoardPrefs.DEFAULTS.probability
    val refresh: () -> Unit = { MBoardBridge.refreshConfig(context) }
    val languages: List<String> = remember {
        (SubtypeSettings.getEnabledSubtypes().map { it.locale().language } + DictScale.DEFAULTS.keys)
            .filter { it.isNotEmpty() }.distinct().sorted()
    }
    SearchSettingsScreen(
        onClickBack = onClickBack,
        title = stringResource(R.string.mboard_probability_title),
        settings = emptyList(),
    ) {
        Scaffold(contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) { innerPadding ->
            Column(Modifier.verticalScroll(rememberScrollState()).then(Modifier.padding(innerPadding))) {
                PreferenceCategory(stringResource(R.string.mboard_probability_category_decision))
                NumberPreference(stringResource(R.string.mboard_prob_correction_ratio), MBoardPrefs.PROB_CORRECTION_RATIO,
                    d.correctionRatio, 1.0..100.0, stringResource(R.string.mboard_prob_correction_ratio_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_prob_conscious_factor), MBoardPrefs.PROB_CONSCIOUS_FACTOR,
                    d.consciousFactor, 0.0..1000.0, stringResource(R.string.mboard_prob_conscious_factor_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_prob_correction_pair_factor), MBoardPrefs.PROB_CORRECTION_PAIR_FACTOR,
                    d.correctionPairFactor, 0.0..100.0, stringResource(R.string.mboard_prob_correction_pair_factor_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_prob_alpha), MBoardPrefs.PROB_ALPHA,
                    d.alpha, 1.0..10_000_000.0, stringResource(R.string.mboard_prob_alpha_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_prob_pair_prior), MBoardPrefs.PROB_PAIR_PRIOR,
                    d.pairPrior, 0.1..1000.0, stringResource(R.string.mboard_prob_pair_prior_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_prob_frequency_exponent), MBoardPrefs.PROB_FREQUENCY_EXPONENT,
                    d.frequencyExponent, 0.1..3.0, stringResource(R.string.mboard_prob_frequency_exponent_summary), onChanged = refresh)

                PreferenceCategory(stringResource(R.string.mboard_probability_category_typos))
                NumberPreference(stringResource(R.string.mboard_prob_case_changed), MBoardPrefs.PROB_CASE_CHANGED,
                    d.caseChanged, 0.01..0.99, stringResource(R.string.mboard_prob_case_changed_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_prob_follow_up), MBoardPrefs.PROB_FOLLOW_UP,
                    d.followUpFactor, 1.0..100.0, stringResource(R.string.mboard_prob_follow_up_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_prob_meant_prior), MBoardPrefs.PROB_MEANT_PRIOR,
                    d.meantPrior, 1.0..100_000.0, stringResource(R.string.mboard_prob_meant_prior_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_prob_learned_rate_floor), MBoardPrefs.PROB_LEARNED_RATE_FLOOR,
                    d.learnedRateFloor, 0.0..1.0, stringResource(R.string.mboard_prob_learned_rate_floor_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_prob_touch_share), MBoardPrefs.PROB_TOUCH_SHARE,
                    d.touchShare, 0.0..1.0, stringResource(R.string.mboard_prob_touch_share_summary), onChanged = refresh)

                languages.forEach { language -> DictionaryScalePreferences(language, refresh) }
            }
        }
    }
}

/** Umrechnung f -> Anteil für [language]: Art (Log/Rang) und ihre Zahlen.  Startwerte aus [DictScale.templateOf]. */
@Composable
private fun DictionaryScalePreferences(language: String, refresh: () -> Unit) {
    val context = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    val scale: DictScale = remember(version) { MBoardPrefs.dictionaryScale(context.prefs(), language) }
    PreferenceCategory(stringResource(R.string.mboard_dict_scale_category, language))
    ListPreference(
        setting = Setting(context, MBoardPrefs.dictKindKey(language), R.string.mboard_dict_scale_kind) {},
        items = listOf(
            stringResource(R.string.mboard_dict_scale_log) to DictScaleKind.LOG.name,
            stringResource(R.string.mboard_dict_scale_rank) to DictScaleKind.RANK.name,
        ),
        default = DictScale.defaultOf(language).kind.name,
        description = stringResource(R.string.mboard_dict_scale_kind_summary),
        onChanged = {
            refresh()
            version++
        },
    )
    when (scale) {
        is DictScale.Log -> {
            NumberPreference(stringResource(R.string.mboard_dict_anchor_share), MBoardPrefs.dictAnchorShareKey(language),
                scale.anchorShare, 0.001..0.5, stringResource(R.string.mboard_dict_anchor_share_summary, scale.anchors.joinToString()), onChanged = refresh)
            NumberPreference(stringResource(R.string.mboard_dict_step), MBoardPrefs.dictStepKey(language),
                scale.step, 1.01..1.5, stringResource(R.string.mboard_dict_step_summary), onChanged = refresh)
        }
        is DictScale.Rank -> {
            NumberPreference(stringResource(R.string.mboard_dict_anchor_rank), MBoardPrefs.dictAnchorRankKey(language),
                scale.anchorRank, 1.0..100_000.0, stringResource(R.string.mboard_dict_anchor_rank_summary, scale.anchors.joinToString()), onChanged = refresh)
            NumberPreference(stringResource(R.string.mboard_dict_ranks_per_step), MBoardPrefs.dictRanksPerStepKey(language),
                scale.ranksPerStep, 1.0..100_000.0, stringResource(R.string.mboard_dict_ranks_per_step_summary), onChanged = refresh)
            NumberPreference(stringResource(R.string.mboard_dict_zipf_sum), MBoardPrefs.dictZipfSumKey(language),
                scale.zipfSum, 1.0..100.0, stringResource(R.string.mboard_dict_zipf_sum_summary), onChanged = refresh)
        }
    }
}
