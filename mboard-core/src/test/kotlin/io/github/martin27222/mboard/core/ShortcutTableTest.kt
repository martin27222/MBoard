package io.github.martin27222.mboard.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShortcutTableTest {
    private val persistence = MemoryPersistence()
    private val core: MBoardCore = newCore(persistence).also {
        it.shortcuts.put("mfg", "Mit freundlichen Grüßen")
        it.shortcuts.put("x12", "https://example.org/a?b=1")
        it.shortcuts.put("bzgl", "bezüglich")
        it.shortcuts.put("adr", "Musterweg 1\n12345 Musterstadt")
        it.shortcuts.put("mz.", "max@example.org")
        it.shortcuts.put("tel#", "0123 456")
    }

    private fun expand(typed: String, atSentenceStart: Boolean, separator: String = ""): String? =
        core.expandShortcut(typed, atSentenceStart, separator)?.target

    @Test fun exactHitIsReplaced() = assertEquals("Mit freundlichen Grüßen", expand("mfg", false))
    @Test fun keyWithDigits() = assertEquals("https://example.org/a?b=1", expand("x12", false))
    @Test fun multiLineTarget() = assertEquals("Musterweg 1\n12345 Musterstadt", expand("adr", false))
    @Test fun noHit() = assertNull(expand("mfgx", false))
    @Test fun caseSensitiveInsideSentence() = assertNull(expand("Mfg", false))

    @Test fun sentenceStartUsesLowerKeyAndCapitalizesTarget() {
        assertEquals("Bezüglich", expand("Bzgl", true))
        assertEquals("Mit freundlichen Grüßen", expand("Mfg", true))
    }

    @Test fun sentenceStartCapitalizesLowerTargetUnlessAddress() {
        assertEquals("Bezüglich", expand("bzgl", true))
        assertEquals("https://example.org/a?b=1", expand("x12", true))
        assertEquals("max@example.org", expand("mz", true, "."))
        core.config = POINTS_CONFIG.copy(capitalizeSentenceStart = false)
        assertEquals("bezüglich", expand("bzgl", true))
    }

    @Test fun disabledByConfig() {
        core.config = POINTS_CONFIG.copy(shortcutsEnabled = false)
        assertNull(expand("mfg", false))
    }

    @Test fun removeAndPersist() {
        assertEquals("bezüglich", persistence.savedShortcuts["bzgl"])
        core.shortcuts.remove("bzgl")
        assertNull(expand("bzgl", false))
        assertFalse(persistence.savedShortcuts.containsKey("bzgl"))
    }

    @Test fun keyValidation() {
        assertTrue(ShortcutTable.isValidKey("x12"))
        assertTrue(ShortcutTable.isValidKey("größe"))
        assertFalse(ShortcutTable.isValidKey("12x"))
        assertFalse(ShortcutTable.isValidKey("m fg"))
        assertFalse(ShortcutTable.isValidKey("m.f"))
        assertFalse(ShortcutTable.isValidKey(""))
        assertTrue(ShortcutTable.isValidKey("mz."))
        assertTrue(ShortcutTable.isValidKey("tel#"))
        assertFalse(ShortcutTable.isValidKey("mz.."))
        assertFalse(ShortcutTable.isValidKey("mz "))
        assertFalse(ShortcutTable.isValidKey("."))
        assertFalse(ShortcutTable.isValidKey("m\uD83D"))
        assertFailsWith<IllegalArgumentException> { core.shortcuts.put("a b", "x") }
    }

    // ---------------------------------------------------------------- Kürzel mit Zeichen am Ende ("mz.")

    @Test fun separatorKeyFiresOnItsCharacterAndConsumesIt() =
        assertEquals(ShortcutHit("max@example.org", consumesSeparator = true), core.expandShortcut("mz", false, "."))

    @Test fun separatorKeyDoesNotFireOnOtherCharacters() {
        assertNull(expand("mz", false, " "))
        assertNull(expand("mz", false, ","))
        assertNull(expand("mz", false))
    }

    @Test fun plainKeyKeepsItsSeparator() =
        assertEquals(ShortcutHit("Mit freundlichen Grüßen", consumesSeparator = false), core.expandShortcut("mfg", false, "."))

    @Test fun separatorKeyWinsOverPlainKey() {
        core.shortcuts.put("mz", "Mainz")
        assertEquals("max@example.org", expand("mz", false, "."))
        assertEquals(ShortcutHit("Mainz", consumesSeparator = false), core.expandShortcut("mz", false, " "))
    }

    @Test fun separatorKeyAtSentenceStart() = assertEquals("Max@example.org", expand("Mz", true, "."))

    /** Zeichen, das die Tastatur als Teil des Wortes tippt ("#"): Kürzel greift beim folgenden Leer-/Satzzeichen. */
    @Test fun keyWithCharacterInsideWordKeepsSeparator() =
        assertEquals(ShortcutHit("0123 456", consumesSeparator = false), core.expandShortcut("tel#", false, " "))

    @Test fun separatorKeyAndItsTargetAreNotLearned() {
        core.commit("mz", "max@example.org")
        core.autoCorrectAndRevert(typed = "mz", corrected = "max@example.org")
        assertEquals(0, core.words.size)
        assertEquals(0L, core.stats.get(Stats.REVERTED))
    }

    @Test fun wordPartOfSeparatorKeyTypedAloneIsLearnedLikeAnyWord() {
        core.type("mz")
        assertEquals(1.0, core.words.scoreAt("mz", 0L, 90.0), 1e-9)
    }
}
