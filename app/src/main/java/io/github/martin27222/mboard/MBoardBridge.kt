// Brücke zwischen Original (HeliBoard) und Bewertungsschicht (mboard-core).
// Je Anschlussstelle im Original genau eine Funktion (Liste: README_MBOARD_CORE.md).
// WHY keine Regeln hier: die Brücke erhebt nur Werte und führt Entscheidungen aus; entschieden wird in mboard-core (testbar).
// WHY alle Funktionen ohne geladenen Kern = Verhalten des Originals: die Datenbank lädt im Hintergrund, Tippen darf nie warten.
package io.github.martin27222.mboard

import android.content.Context
import android.content.res.Configuration
import com.android.inputmethod.latin.utils.BinaryDictionaryUtils
import helium314.keyboard.keyboard.Keyboard
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.DictionaryFacilitator
import helium314.keyboard.latin.LastComposedWord
import helium314.keyboard.latin.NgramContext
import helium314.keyboard.latin.RichInputConnection
import helium314.keyboard.latin.WordComposer
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.settings.SettingsValues
import helium314.keyboard.latin.suggestions.SuggestedWordInfo
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.prefs
import io.github.martin27222.mboard.core.CommitKind
import io.github.martin27222.mboard.core.CoreConfig
import io.github.martin27222.mboard.core.Decision
import io.github.martin27222.mboard.core.DecisionInput
import io.github.martin27222.mboard.core.FingerOffsets
import io.github.martin27222.mboard.core.KeyPoint
import io.github.martin27222.mboard.core.LanguageSource
import io.github.martin27222.mboard.core.LearnContext
import io.github.martin27222.mboard.core.MBoardCore
import io.github.martin27222.mboard.core.OffsetEstimate
import io.github.martin27222.mboard.core.OriginalSuggestion
import io.github.martin27222.mboard.core.OriginalView
import io.github.martin27222.mboard.core.Posture
import io.github.martin27222.mboard.core.RevertTrail
import io.github.martin27222.mboard.core.SentenceStart
import io.github.martin27222.mboard.core.ShortcutHit
import io.github.martin27222.mboard.core.TouchInput
import io.github.martin27222.mboard.core.WordForms
import java.lang.ref.WeakReference
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReferenceArray
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

object MBoardBridge {
    private const val TAG: String = "MBoardBridge"

    /** So viele Zeichen je Wort führt das Original Fingerpunkte (WordComposer.MAX_WORD_LENGTH). */
    private const val MAX_TRACKED_TAPS: Int = 48

    /** Quelle eigener Kandidaten in der Vorschlagsliste des Originals. */
    private val PERSONAL_DICTIONARY: Dictionary = Dictionary.PhonyDictionary("mboard_personal")

    /** So viel Text vor dem Cursor wird für den Abgleich mit einer älteren Übernahme gelesen. */
    private const val LOOK_BEHIND_CHARS: Int = 300

    /** Rücknehmbare Übernahmen des aktuellen Felds (Autokorrektur, Kürzel) mit dem Objekt des Originals dazu. */
    private val revertTrail = RevertTrail<LastComposedWord>()

    /**
     * Textverbindung des Originals, für die Satzanfang-Erkennung auch im Vorschlags-Thread.
     * WHY gemerkt: die Anschlussstelle in Suggest.kt hat keine Verbindung; das Original liest dort selbst Text (NgramContext).
     * WHY schwach: hält sonst den Tastatur-Dienst über sein Ende hinaus fest.
     */
    @Volatile private var connectionRef: WeakReference<RichInputConnection>? = null

    /** Tastenmitten der zuletzt benutzten Tastatur.  WHY gemerkt: je Tastendruck gebraucht, ändert sich nur beim Layout-Wechsel. */
    @Volatile private var keyCentres: Pair<Keyboard, Map<Char, KeyPoint>>? = null

    /** Fingerpunkt nach Abzug (Pixel) und abgezogener Versatz eines Zeichens. */
    private class AppliedTap(val x: Int, val y: Int, val offset: OffsetEstimate)

    /**
     * Je Zeichen-Index des laufenden Worts der zuletzt gespeicherte Fingerpunkt ([correctedTouchPoint]).
     * WHY: gelernt wird aus Rohpunkten, das Original speichert nur den verschobenen Punkt.
     * WHY Index statt Liste: das Original überschreibt beim Weitertippen nach Löschen denselben Index; passt der Punkt
     *     beim Lesen nicht mehr ([touchInput]), gilt der Rohpunkt als unbekannt.
     * WHY atomar: geschrieben im UI-Thread, gelesen auch im Vorschlags-Thread.
     */
    private val appliedTaps = AtomicReferenceArray<AppliedTap?>(MAX_TRACKED_TAPS)

    private val loadStarted = AtomicBoolean(false)
    private val state = MutableStateFlow<MBoardCore?>(null)

    /** Geladener Kern; null, solange die Datenbank noch lädt.  Die Einstellungen beobachten diesen Wert. */
    val core: StateFlow<MBoardCore?> = state

    /** Lädt die Datenbank einmal im Hintergrund. */
    fun ensureLoaded(context: Context) {
        if (!loadStarted.compareAndSet(false, true)) return
        val appContext: Context = context.applicationContext
        val database = MBoardDatabase(appContext)
        database.load { persisted ->
            if (persisted == null) {
                loadStarted.set(false) // nächster Feldwechsel versucht es erneut
            } else {
                val loaded = MBoardCore(persisted, database, MBoardPrefs.readConfig(appContext.prefs()))
                loaded.prune(System.currentTimeMillis())
                state.value = loaded
                Log.i(TAG, "loaded ${loaded.words.size} words, ${loaded.pairs.size} pairs")
            }
        }
    }

    /** Übernimmt geänderte Einstellungen in den Kern. */
    fun refreshConfig(context: Context) {
        state.value?.config = MBoardPrefs.readConfig(context.prefs())
    }

    /** Tastenmitten der zuletzt benutzten Tastatur (Tasten-Einheiten); leer, wenn seit dem Start nicht getippt wurde.  Für die Einstellungen. */
    fun lastKeyCentres(): Map<Char, KeyPoint> = keyCentres?.second ?: emptyMap()

    // ---------------------------------------------------------------- Anschlussstellen

    /** InputLogic.startInput: bei jedem Feldwechsel Kern laden bzw. Einstellungen übernehmen. */
    @JvmStatic
    fun onStartInput(context: Context, connection: RichInputConnection) {
        connectionRef = WeakReference(connection)
        ensureLoaded(context)
        refreshConfig(context)
        revertTrail.clear() // Textstellen gelten nur im alten Feld
        state.value?.onFieldChanged()
    }

    /**
     * InputLogic.handleSeparatorEvent: Treffer, wenn das getippte Wort ein Kürzel ist, sonst null.
     * [separatorCodePoint]: das Zeichen, das das Wort gerade beendet; gehört es zum Kürzel ("mz."), meldet der Treffer das.
     */
    @JvmStatic
    fun shortcutExpansion(wordComposer: WordComposer, separatorCodePoint: Int): ShortcutHit? {
        val loaded: MBoardCore = state.value ?: return null
        // WHY nicht bei Wischen/wieder aufgenommenem Wort: dort wurde das Kürzel nicht gerade getippt (unerwartetes Ersetzen).
        if (wordComposer.isBatchMode || wordComposer.isResumed) return null
        val separator: String = if (Character.isValidCodePoint(separatorCodePoint)) String(Character.toChars(separatorCodePoint)) else ""
        return loaded.expandShortcut(wordComposer.typedWord, atSentenceStart(wordComposer), separator)
    }

    /**
     * Suggest.getSuggestedWordsForNonBatchInput: ersetzt die Autokorrektur-Entscheidung des Originals.
     * Bei Korrektur auf ein eigenes Wort oder einen anderen Vorschlag steht dieser danach an erster Stelle von [suggestionsContainer]
     * (das Original übernimmt bei Autokorrektur den ersten Eintrag).
     * [originalAllowsCorrection]: Vorprüfung des Originals, nur fürs Entscheidungs-Protokoll.
     */
    @JvmStatic
    fun decideAutoCorrection(
        originalAllowsCorrection: Boolean,
        originalHasAutoCorrection: Boolean,
        typedWord: String,
        trailingSingleQuotesCount: Int,
        suggestionsContainer: MutableList<SuggestedWordInfo>,
        wordComposer: WordComposer,
        isCorrectionEnabled: Boolean,
        facilitator: DictionaryFacilitator,
        ngramContext: NgramContext,
        keyboard: Keyboard,
    ): Boolean {
        val loaded: MBoardCore = state.value ?: return originalHasAutoCorrection
        if (typedWord.isEmpty() || trailingSingleQuotesCount > 0 || wordComposer.isBatchMode) return originalHasAutoCorrection
        val sentenceStart: Boolean = atSentenceStart(wordComposer)
        val input = DecisionInput(
            typed = typedWord,
            atSentenceStart = sentenceStart,
            typedInDictionary = facilitator.isValidSpellingWord(typedWord)
                || (sentenceStart && facilitator.isValidSpellingWord(WordForms.lowerFirst(typedWord))),
            originalCorrection = if (originalHasAutoCorrection) suggestionsContainer.firstOrNull()?.word else null,
            correctionAllowed = isCorrectionEnabled && wordComposer.isComposingWord && !wordComposer.isResumed,
            appMode = loaded.appRules.modeFor(Settings.getValues().mInputAttributes.mTargetApplicationPackageName),
            nowMs = System.currentTimeMillis(),
            prevWord = prevWord(ngramContext),
            originalSuggestions = suggestionsContainer.map { it.word },
            // WHY immer erhoben: Tipp-Ort-Faktor prüft seinen Schalter selbst; das Protokoll zeigt den Finger-Versatz auch ohne ihn
            touch = touchInput(wordComposer, typedWord, keyboard),
        )
        val loggedSuggestions: Int = loaded.config.originalSuggestionsConsidered
        val original: () -> OriginalView = {
            originalView(originalAllowsCorrection, originalHasAutoCorrection, typedWord, suggestionsContainer, loggedSuggestions)
        }
        return when (val decision: Decision = loaded.decide(input, languageSource(facilitator), original)) {
            Decision.KeepTyped -> false
            Decision.UseOriginal -> originalHasAutoCorrection
            is Decision.Correct -> {
                moveToFront(decision.word, suggestionsContainer)
                true
            }
        }
    }

    /** InputLogic.commitChosenWord: ein Wort wurde ins Feld übernommen. */
    @JvmStatic
    fun onWordCommitted(
        wordComposer: WordComposer,
        chosenWord: String,
        commitType: Int,
        settingsValues: SettingsValues,
        facilitator: DictionaryFacilitator,
        hasSlowInputConnection: Boolean,
        ngramContext: NgramContext,
    ) {
        val loaded: MBoardCore = state.value ?: return
        if (wordComposer.isBatchMode) return // Wischen ist kein Ziel (README_MBOARD_CORE.md "Regeln")
        val kind: CommitKind = when (commitType) {
            LastComposedWord.COMMIT_TYPE_USER_TYPED_WORD -> CommitKind.TYPED
            LastComposedWord.COMMIT_TYPE_MANUAL_PICK -> CommitKind.PICKED
            LastComposedWord.COMMIT_TYPE_DECIDED_WORD -> CommitKind.DECIDED
            else -> return
        }
        val typed: String = wordComposer.typedWord
        if (typed.isEmpty() && kind != CommitKind.PICKED) return
        loaded.onCommitted(
            typed = typed,
            committed = chosenWord,
            kind = kind,
            atSentenceStart = atSentenceStart(wordComposer),
            prevWord = prevWord(ngramContext),
            isInDictionary = { facilitator.isValidSpellingWord(it) },
            languages = languageSource(facilitator),
            context = learnContext(loaded, settingsValues, facilitator, hasSlowInputConnection),
            touch = KeyboardSwitcher.getInstance().keyboard?.let { touchInput(wordComposer, typed, it) },
        )
    }

    /**
     * WordComposer.applyProcessedEvent: Fingerpunkt des [index]-ten Zeichens ([codePoint]) um den gelernten Finger-Versatz
     * zurückschieben, bevor das Original ihn speichert; liefert {x, y} in Pixeln.  [typedWord] enthält das Zeichen schon.
     * Unverändert ohne Kern, ohne Tastatur, bei Kennwerten statt Punkt (< 0) und für Zeichen ohne eigene Taste.
     */
    @JvmStatic
    fun correctedTouchPoint(index: Int, typedWord: CharSequence, codePoint: Int, x: Int, y: Int): IntArray {
        if (index !in 0 until MAX_TRACKED_TAPS) return intArrayOf(x, y)
        val offset: OffsetEstimate? = fingerOffsetAt(index, typedWord, codePoint, x, y)
        val keyboard: Keyboard? = KeyboardSwitcher.getInstance().keyboard
        if (offset == null || keyboard == null) {
            appliedTaps.set(index, null)
            return intArrayOf(x, y)
        }
        val corrected = AppliedTap(
            (x - offset.x * keyboard.mMostCommonKeyWidth).roundToInt(), (y - offset.y * keyboard.mMostCommonKeyHeight).roundToInt(), offset,
        )
        appliedTaps.set(index, corrected)
        return intArrayOf(corrected.x, corrected.y)
    }

    /** InputLogic.revertCommit: Autokorrektur per Löschtaste zurückgenommen, [typedWord] steht wieder im Feld. */
    @JvmStatic
    fun onCommitReverted(
        typedWord: String,
        settingsValues: SettingsValues,
        facilitator: DictionaryFacilitator,
        hasSlowInputConnection: Boolean,
    ) {
        val loaded: MBoardCore = state.value ?: return
        if (typedWord.isEmpty()) return
        loaded.onReverted(typedWord, learnContext(loaded, settingsValues, facilitator, hasSlowInputConnection))
    }

    /** InputLogic.commitChosenWord, nach `mWordComposer.commitWord`: merkt eine rücknehmbare Übernahme samt Textstelle. */
    @JvmStatic
    fun onCommitFinished(lastComposedWord: LastComposedWord, connection: RichInputConnection) {
        if (!connection.isCursorPositionKnown) {
            revertTrail.clear()
            return
        }
        val committed: String = lastComposedWord.mCommittedWord.toString()
        // der Text ist übernommen, das Trennzeichen folgt erst -> Cursor steht am Wortende
        val endPos: Int = connection.expectedSelectionEnd
        revertTrail.remember(
            committed, lastComposedWord.mSeparatorString, endPos, lastComposedWord.takeIf { it.canRevertCommit() }
        )
    }

    /**
     * InputLogic.handleBackspaceEvent, vor dem Zurücknehmen des Originals: wurde bis hinter Wort + Trennzeichen einer
     * älteren Übernahme zurückgelöscht, liefert das diese als "letztes Wort" -> das Original nimmt sie wie gewohnt zurück.
     * Sonst [current].
     */
    @JvmStatic
    fun olderRevertibleCommit(connection: RichInputConnection, current: LastComposedWord): LastComposedWord {
        if (connection.hasSelection()) return current
        val reach: Int = olderRevertReach(connection)
        if (reach <= 0) return current
        val text: CharSequence = connection.getTextBeforeCursor(LOOK_BEHIND_CHARS, 0) ?: return current
        val older: LastComposedWord =
            revertTrail.takeAfterSeparator(text, connection.expectedSelectionStart, reach) ?: return current
        return reactivated(older, older.mSeparatorString)
    }

    /**
     * InputLogic.handleBackspaceEvent, nach dem Löschen einer Auswahl (Wisch-Löschen): endet der Text jetzt genau
     * mit einer älteren Übernahme, liefert das diese (ohne Trennzeichen, es ist schon gelöscht); sonst null.
     */
    @JvmStatic
    fun olderRevertibleCommitAtWordEnd(connection: RichInputConnection): LastComposedWord? {
        val reach: Int = olderRevertReach(connection)
        if (reach <= 0) return null
        val text: CharSequence = connection.getTextBeforeCursor(LOOK_BEHIND_CHARS, 0) ?: return null
        val older: LastComposedWord =
            revertTrail.takeAtWordEnd(text, connection.expectedSelectionStart, reach) ?: return null
        return reactivated(older, LastComposedWord.NOT_A_SEPARATOR)
    }

    /** InputLogic.unlearnWord: das Original meldet ein gelöschtes, bearbeitetes oder zurückgenommenes Wort. */
    @JvmStatic
    fun onWordUnlearned(word: String) {
        state.value?.onUnlearned(word, System.currentTimeMillis())
    }

    // ---------------------------------------------------------------- Helfer

    /**
     * Versatz für den Tipp [index] (Rohpunkt [x]/[y] in Pixeln); [OffsetEstimate.NONE] = Rohpunkt bleibt, ist aber bekannt
     * (z.B. Baustein aus, Zeichen ohne eigene Taste); null = kein verwertbarer Punkt.
     * Taste davor = das Zeichen davor im Getippten: dort kam der Finger her.
     */
    private fun fingerOffsetAt(index: Int, typedWord: CharSequence, codePoint: Int, x: Int, y: Int): OffsetEstimate? {
        val loaded: MBoardCore = state.value ?: return null
        val keyboard: Keyboard = KeyboardSwitcher.getInstance().keyboard ?: return null
        // WHY < 0: das Original trägt dort Kennwerte ein (kein Punkt, Vorschlagsleiste, externe Tastatur; Constants.*_COORDINATE)
        if (x < 0 || y < 0 || index > typedWord.length - 1) return null
        val keyWidth: Double = keyboard.mMostCommonKeyWidth.toDouble()
        val keyHeight: Double = keyboard.mMostCommonKeyHeight.toDouble()
        if (keyWidth <= 0.0 || keyHeight <= 0.0) return null
        if (codePoint !in Char.MIN_VALUE.code..Char.MAX_VALUE.code) return OffsetEstimate.NONE
        val keys: Map<Char, KeyPoint> = keyCentresOf(keyboard, keyWidth, keyHeight)
        val key: Char = Character.toLowerCase(codePoint).toChar()
        if (key !in keys) return OffsetEstimate.NONE
        val prev: Char = if (index == 0) FingerOffsets.WORD_START else typedWord[index - 1].lowercaseChar()
        return loaded.fingerOffset(posture(), prev, key, keys)
    }

    /** Hoch- oder Querformat, wie das Original es für seine Tastaturgröße nutzt. */
    private fun posture(): Posture =
        if (Settings.getValues().mDisplayOrientation == Configuration.ORIENTATION_LANDSCAPE) Posture.LANDSCAPE else Posture.PORTRAIT

    /** Reichweite in Wörtern, in der ältere Übernahmen zurückgenommen werden dürfen; 0 = gar nicht. */
    private fun olderRevertReach(connection: RichInputConnection): Int {
        val config: CoreConfig = state.value?.config ?: return 0
        return if (config.revertOlderEnabled && connection.isCursorPositionKnown) config.revertOlderWords else 0
    }

    /** WHY Kopie: das gemerkte Objekt wurde vom Original beim nächsten Tastendruck abgeschaltet (`deactivate`). */
    private fun reactivated(word: LastComposedWord, separator: String): LastComposedWord = LastComposedWord(
        word.mEvents, word.mInputPointers, word.mTypedWord, word.mCommittedWord, separator, word.mNgramContext, word.mCapitalizedMode
    )

    /**
     * Wort steht am Satzanfang: Umschalt-Automatik des Originals hat großgeschrieben (gleiche Bedingung wie
     * InputLogic.performAdditionToUserHistoryDictionary) ODER der Text davor beginnt einen Satz ([SentenceStart]).
     * WHY beides: Automatik aus (Vorgabe Martin) -> nur der Text zeigt den Satzanfang; Automatik an -> ihr Urteil gilt weiter.
     */
    private fun atSentenceStart(wordComposer: WordComposer): Boolean {
        if (wordComposer.wasAutoCapitalized() && !wordComposer.isMostlyCaps) return true
        val connection: RichInputConnection = connectionRef?.get() ?: return false
        val text: CharSequence = connection.getTextBeforeCursor(SentenceStart.LOOK_BEHIND_CHARS, 0) ?: return false
        return SentenceStart.isAt(text, complete = text.length < SentenceStart.LOOK_BEHIND_CHARS)
    }

    /**
     * Fingerpunkt je getipptem Zeichen und Tastenmitten, in Tasten-Einheiten; null, wenn die Punkte nicht zum Getippten passen.
     * WHY nicht bei wieder aufgenommenem Wort / Cursor im Wort: dort stammen die Zeichen nicht der Reihe nach aus Tastendrücken.
     * WHY Längenvergleich: das Original führt einen Punkt je Zeichen; weicht die Zahl ab (z.B. Zeichen außerhalb der BMP), ist die Zuordnung unklar.
     */
    private fun touchInput(wordComposer: WordComposer, typedWord: String, keyboard: Keyboard): TouchInput? {
        if (wordComposer.isResumed || wordComposer.isCursorFrontOrMiddleOfComposingWord) return null
        val pointers = wordComposer.inputPointers
        val keyWidth: Double = keyboard.mMostCommonKeyWidth.toDouble()
        val keyHeight: Double = keyboard.mMostCommonKeyHeight.toDouble()
        if (pointers.pointerSize != typedWord.length || keyWidth <= 0.0 || keyHeight <= 0.0) return null
        val xs: IntArray = pointers.xCoordinates
        val ys: IntArray = pointers.yCoordinates
        if (xs.size < typedWord.length || ys.size < typedWord.length) return null
        // WHY < 0: das Original trägt dort Kennwerte ein (kein Punkt, Vorschlagsleiste, externe Tastatur; Constants.*_COORDINATE)
        val points: List<KeyPoint?> = typedWord.indices.map { index ->
            if (xs[index] < 0 || ys[index] < 0) null else KeyPoint(xs[index] / keyWidth, ys[index] / keyHeight)
        }
        // abgezogener Versatz nur, wenn der gemerkte Punkt noch der gespeicherte ist; sonst Rohpunkt unbekannt (nicht lernen)
        val offsets: List<OffsetEstimate?> = typedWord.indices.map { index ->
            appliedTaps.get(index)?.takeIf { it.x == xs[index] && it.y == ys[index] }?.offset
        }
        return TouchInput(points, keyCentresOf(keyboard, keyWidth, keyHeight), offsets, posture())
    }

    /** Mitte jeder Buchstaben-Taste (klein) von [keyboard], in Tasten-Einheiten. */
    private fun keyCentresOf(keyboard: Keyboard, keyWidth: Double, keyHeight: Double): Map<Char, KeyPoint> {
        keyCentres?.takeIf { it.first === keyboard }?.let { return it.second }
        val centres: Map<Char, KeyPoint> = keyboard.sortedKeys
            .filter { it.code in Char.MIN_VALUE.code..Char.MAX_VALUE.code && Character.isLetter(it.code) }
            .associate { key ->
                Character.toLowerCase(key.code).toChar() to KeyPoint((key.x + key.width / 2.0) / keyWidth, (key.y + key.height / 2.0) / keyHeight)
            }
        keyCentres = Pair(keyboard, centres)
        return centres
    }

    /**
     * Wort direkt vor dem aktuellen, wie das Original es für seine Vorhersage liest; null am Satz-/Feldanfang oder ohne Wort davor.
     * WHY aus dem Original statt eigener Merkliste: stimmt auch nach Cursor-Sprung und Löschen mit dem Text überein.
     */
    private fun prevWord(ngramContext: NgramContext): String? =
        ngramContext.getNthPrevWord(1)?.toString()?.takeIf { it.isNotEmpty() }

    /**
     * Geladene Sprachen und Abfragen "Häufigkeitswert je Hauptwörterbuch, in dem das Wort steht" und "… nach dem Wort davor"
     * (Sprachcode ohne Land: en_US und en_GB = "en", der größere Wert zählt).
     */
    private fun languageSource(facilitator: DictionaryFacilitator): LanguageSource = LanguageSource(
        available = facilitator.mboardLocales().map { it.language }.filter { it.isNotEmpty() }.toSet(),
        frequenciesOf = { word -> byLanguage(facilitator.mboardMainDictionaryFrequencies(word)) },
        ngramFrequenciesOf = { prev, word -> byLanguage(facilitator.mboardMainDictionaryNgramFrequencies(prev, word)) },
    )

    /** Sprachcode ohne Land; mehrere Wörterbücher einer Sprache: der größere Wert. */
    private fun byLanguage(values: Map<Locale, Int>): Map<String, Int> =
        values.entries.filter { it.key.language.isNotEmpty() }
            .groupBy({ it.key.language }, { it.value })
            .mapValues { (_, list) -> list.max() }

    private fun learnContext(
        loaded: MBoardCore,
        settingsValues: SettingsValues,
        facilitator: DictionaryFacilitator,
        hasSlowInputConnection: Boolean,
    ): LearnContext = LearnContext(
        appMode = loaded.appRules.modeFor(settingsValues.mInputAttributes.mTargetApplicationPackageName),
        // gleiche Sperren wie das Original: Inkognito/Passwort, Feld ohne Vorschläge, träge Verbindung (dort meldet es kein Löschen)
        fieldBlocksLearning = settingsValues.mIncognitoModeEnabled || !settingsValues.needsToLookupSuggestions() || hasSlowInputConnection,
        nowMs = System.currentTimeMillis(),
        privateField = settingsValues.mIncognitoModeEnabled, // Original: Inkognito-Einstellung, Passwortfeld, App-Flag "nicht lernen"
    )

    /**
     * Werte des Originals fürs Entscheidungs-Protokoll; [suggestions] ohne das Getippte, bester zuerst, höchstens [limit].
     * WHY eigene Normierung: das Original rechnet sie in AutoCorrectionUtils.suggestionExceedsThreshold nur intern.
     *     Abweichung möglich bei Großschreib-Modus: dort normiert das Original mit dem großgeschriebenen Getippten.
     */
    private fun originalView(
        allowsCorrection: Boolean,
        hasCorrection: Boolean,
        typedWord: String,
        suggestions: List<SuggestedWordInfo>,
        limit: Int,
    ): OriginalView {
        val values: SettingsValues = Settings.getValues()
        return OriginalView(
            allowsCorrection = allowsCorrection,
            hasCorrection = hasCorrection,
            // WHY: das Original setzt Float.MAX_VALUE, wenn Autokorrektur im Feld aus ist (SettingsValues)
            threshold = values.mAutoCorrectionThreshold.takeIf { it != Float.MAX_VALUE },
            scoreLimit = values.mScoreLimitForAutocorrect,
            suggestions = suggestions.take(limit).map { s ->
                OriginalSuggestion(
                    s.word, s.score, BinaryDictionaryUtils.calcNormalizedScore(typedWord, s.word, s.score), s.sourceDict.mDictType
                )
            },
        )
    }

    private fun moveToFront(word: String, suggestions: MutableList<SuggestedWordInfo>) {
        val existing: SuggestedWordInfo? = suggestions.firstOrNull { it.word == word }
        if (existing != null) suggestions.remove(existing)
        suggestions.add(0, existing ?: SuggestedWordInfo(
            word, "", SuggestedWordInfo.MAX_SCORE, SuggestedWordInfo.KIND_CORRECTION,
            PERSONAL_DICTIONARY, SuggestedWordInfo.NOT_AN_INDEX, SuggestedWordInfo.NOT_A_CONFIDENCE
        ))
    }
}
