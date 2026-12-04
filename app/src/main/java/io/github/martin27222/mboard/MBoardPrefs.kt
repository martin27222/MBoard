// Einstellungs-Schlüssel der Bewertungsschicht und Umwandlung in CoreConfig.
// Exports: MBoardPrefs.  Dependencies: CoreConfig (mboard-core), SharedPreferences des Originals.
// WHY eigene Datei statt Settings/Defaults des Originals: keine Änderung an Originaldateien; Defaults stehen nur in CoreConfig.
package io.github.martin27222.mboard

import android.content.SharedPreferences
import helium314.keyboard.latin.utils.Log
import io.github.martin27222.mboard.core.CoreConfig
import io.github.martin27222.mboard.core.ScoreScale
import io.github.martin27222.mboard.core.ScoringModel
import kotlin.math.roundToInt

object MBoardPrefs {
    private const val TAG: String = "MBoardPrefs"
    const val SHORTCUTS_ENABLED: String = "mboard_shortcuts_enabled"
    const val LEARNING_ENABLED: String = "mboard_learning_enabled"
    const val SCORING_ENABLED: String = "mboard_scoring_enabled"
    const val CAPITALIZE_SENTENCE_START: String = "mboard_capitalize_sentence_start"
    const val LEARN_SENTENCE_START: String = "mboard_learn_sentence_start"
    const val UNLEARN_REACH_WORDS: String = "mboard_unlearn_reach_words"
    const val REVERT_OLDER_ENABLED: String = "mboard_revert_older_enabled"
    const val REVERT_OLDER_WORDS: String = "mboard_revert_older_words"
    const val POINTS_TYPED: String = "mboard_points_typed"
    const val POINTS_REVERTED: String = "mboard_points_reverted"
    const val POINTS_PICKED: String = "mboard_points_picked"
    const val HALF_LIFE_DAYS: String = "mboard_half_life_days"
    const val PROTECT_THRESHOLD: String = "mboard_protect_threshold"
    const val CANDIDATE_MIN_SCORE: String = "mboard_candidate_min_score"
    const val DELETE_THRESHOLD: String = "mboard_delete_threshold"
    const val DISTANCE_FACTOR: String = "mboard_distance_factor"
    const val OWN_CORRECTION_MIN_WEIGHT: String = "mboard_own_correction_min_weight"
    const val ORIGINAL_CORRECTION_MIN_WEIGHT: String = "mboard_original_correction_min_weight"
    const val SCORE_SCALE: String = "mboard_score_scale"
    const val SCORING_MODEL: String = "mboard_scoring_model"
    const val DECISION_LOG_ENABLED: String = "mboard_decision_log_enabled"
    const val DECISION_LOG_WORDS: String = "mboard_decision_log_words"
    const val ORIGINAL_SUGGESTIONS_CONSIDERED: String = "mboard_original_suggestions_considered"
    const val LANGUAGE_ENABLED: String = "mboard_language_enabled"
    const val LANGUAGE_WINDOW_WORDS: String = "mboard_language_window_words"
    const val LANGUAGE_RECENCY: String = "mboard_language_recency"
    const val LANGUAGE_FLOOR: String = "mboard_language_floor"
    const val LANGUAGE_WEIGHT: String = "mboard_language_weight"
    const val TYPOS_ENABLED: String = "mboard_typos_enabled"
    const val TYPO_STRENGTH: String = "mboard_typo_strength"
    const val LETTERS_PER_TYPO: String = "mboard_letters_per_typo"
    const val TOUCH_ENABLED: String = "mboard_touch_enabled"
    const val TOUCH_MAX_STEPS: String = "mboard_touch_max_steps"
    const val FINGER_ENABLED: String = "mboard_finger_enabled"
    const val FINGER_HALF_TAPS: String = "mboard_finger_half_taps"
    const val FINGER_MAX_SHIFT: String = "mboard_finger_max_shift"
    const val FINGER_RADIUS: String = "mboard_finger_radius"
    const val FINGER_MAX_TAPS: String = "mboard_finger_max_taps"
    const val PAIRS_ENABLED: String = "mboard_pairs_enabled"
    const val PAIR_BONUS: String = "mboard_pair_bonus"
    const val MAX_PAIRS: String = "mboard_max_pairs"

    /** Einzige Quelle der Startwerte. */
    val DEFAULTS: CoreConfig = CoreConfig()

    /**
     * Liest die Einstellungen.  Die Eingabe-Dialoge prüfen Wertebereiche; kommt trotzdem ein ungültiger Wert an
     * (z.B. wiederhergestellte Einstellungen), gelten die Startwerte und der Fehler wird geloggt (Tastatur darf nicht abstürzen).
     */
    fun readConfig(prefs: SharedPreferences): CoreConfig = try {
        readStoredConfig(prefs)
    } catch (e: IllegalArgumentException) {
        Log.e(TAG, "invalid settings, using defaults", e)
        DEFAULTS
    }

    private fun readStoredConfig(prefs: SharedPreferences): CoreConfig = CoreConfig(
        shortcutsEnabled = prefs.getBoolean(SHORTCUTS_ENABLED, DEFAULTS.shortcutsEnabled),
        learningEnabled = prefs.getBoolean(LEARNING_ENABLED, DEFAULTS.learningEnabled),
        scoringEnabled = prefs.getBoolean(SCORING_ENABLED, DEFAULTS.scoringEnabled),
        capitalizeSentenceStart = prefs.getBoolean(CAPITALIZE_SENTENCE_START, DEFAULTS.capitalizeSentenceStart),
        learnSentenceStart = prefs.getBoolean(LEARN_SENTENCE_START, DEFAULTS.learnSentenceStart),
        unlearnReachWords = number(prefs, UNLEARN_REACH_WORDS, DEFAULTS.unlearnReachWords.toDouble()).roundToInt(),
        revertOlderEnabled = prefs.getBoolean(REVERT_OLDER_ENABLED, DEFAULTS.revertOlderEnabled),
        revertOlderWords = number(prefs, REVERT_OLDER_WORDS, DEFAULTS.revertOlderWords.toDouble()).roundToInt(),
        pointsTyped = number(prefs, POINTS_TYPED, DEFAULTS.pointsTyped),
        pointsReverted = number(prefs, POINTS_REVERTED, DEFAULTS.pointsReverted),
        pointsPicked = number(prefs, POINTS_PICKED, DEFAULTS.pointsPicked),
        halfLifeDays = number(prefs, HALF_LIFE_DAYS, DEFAULTS.halfLifeDays),
        protectThreshold = number(prefs, PROTECT_THRESHOLD, DEFAULTS.protectThreshold),
        candidateMinScore = number(prefs, CANDIDATE_MIN_SCORE, DEFAULTS.candidateMinScore),
        deleteThreshold = number(prefs, DELETE_THRESHOLD, DEFAULTS.deleteThreshold),
        distanceFactor = number(prefs, DISTANCE_FACTOR, DEFAULTS.distanceFactor),
        ownCorrectionMinWeight = number(prefs, OWN_CORRECTION_MIN_WEIGHT, DEFAULTS.ownCorrectionMinWeight),
        originalCorrectionMinWeight = number(prefs, ORIGINAL_CORRECTION_MIN_WEIGHT, DEFAULTS.originalCorrectionMinWeight),
        scoreScale = scoreScale(prefs),
        decisionLogEnabled = prefs.getBoolean(DECISION_LOG_ENABLED, DEFAULTS.decisionLogEnabled),
        decisionLogWords = number(prefs, DECISION_LOG_WORDS, DEFAULTS.decisionLogWords.toDouble()).roundToInt(),
        originalSuggestionsConsidered =
            number(prefs, ORIGINAL_SUGGESTIONS_CONSIDERED, DEFAULTS.originalSuggestionsConsidered.toDouble()).roundToInt(),
        languageEnabled = prefs.getBoolean(LANGUAGE_ENABLED, DEFAULTS.languageEnabled),
        languageWindowWords = number(prefs, LANGUAGE_WINDOW_WORDS, DEFAULTS.languageWindowWords.toDouble()).roundToInt(),
        languageRecency = number(prefs, LANGUAGE_RECENCY, DEFAULTS.languageRecency),
        languageFloor = number(prefs, LANGUAGE_FLOOR, DEFAULTS.languageFloor),
        languageWeight = number(prefs, LANGUAGE_WEIGHT, DEFAULTS.languageWeight),
        typosEnabled = prefs.getBoolean(TYPOS_ENABLED, DEFAULTS.typosEnabled),
        typoStrength = number(prefs, TYPO_STRENGTH, DEFAULTS.typoStrength),
        lettersPerTypo = number(prefs, LETTERS_PER_TYPO, DEFAULTS.lettersPerTypo.toDouble()).roundToInt(),
        touchEnabled = prefs.getBoolean(TOUCH_ENABLED, DEFAULTS.touchEnabled),
        touchMaxSteps = number(prefs, TOUCH_MAX_STEPS, DEFAULTS.touchMaxSteps),
        fingerOffsetEnabled = prefs.getBoolean(FINGER_ENABLED, DEFAULTS.fingerOffsetEnabled),
        fingerHalfTaps = number(prefs, FINGER_HALF_TAPS, DEFAULTS.fingerHalfTaps),
        fingerMaxShift = number(prefs, FINGER_MAX_SHIFT, DEFAULTS.fingerMaxShift),
        fingerNeighbourRadius = number(prefs, FINGER_RADIUS, DEFAULTS.fingerNeighbourRadius),
        fingerMaxTapsPerKey = number(prefs, FINGER_MAX_TAPS, DEFAULTS.fingerMaxTapsPerKey),
        pairsEnabled = prefs.getBoolean(PAIRS_ENABLED, DEFAULTS.pairsEnabled),
        pairBonus = number(prefs, PAIR_BONUS, DEFAULTS.pairBonus),
        maxPairs = number(prefs, MAX_PAIRS, DEFAULTS.maxPairs.toDouble()).roundToInt(),
        scoringModel = byName(prefs, SCORING_MODEL, ScoringModel.entries, DEFAULTS.scoringModel),
    )

    /**
     * Gespeichert als Name ([ScoreScale.name]).  Unbekannter Name -> Fehler, [readConfig] nimmt dann die Startwerte und loggt.
     * WHY Name statt Zahl: Reihenfolge der Auswahl darf sich ändern, ohne gespeicherte Werte umzudeuten.
     */
    private fun scoreScale(prefs: SharedPreferences): ScoreScale = byName(prefs, SCORE_SCALE, ScoreScale.entries, DEFAULTS.scoreScale)

    /** Auswahl, gespeichert als Name ([Enum.name]); unbekannter Name -> Fehler (s. [scoreScale]). */
    private fun <T : Enum<T>> byName(prefs: SharedPreferences, key: String, entries: List<T>, default: T): T {
        val name: String = prefs.getString(key, null) ?: return default
        return entries.firstOrNull { it.name == name } ?: throw IllegalArgumentException("unknown value $name for $key")
    }

    /** Zahlen liegen als Text vor (exakte Dezimalwerte, kein Float-Rauschen wie 1,4999). */
    fun number(prefs: SharedPreferences, key: String, default: Double): Double =
        prefs.getString(key, null)?.let { parseNumber(it) } ?: default

    /** Akzeptiert Komma und Punkt; null bei ungültiger Eingabe. */
    fun parseNumber(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
}
