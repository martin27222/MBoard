// Tipp-Ort: wo der Finger je Buchstabe aufkam und wo die Tasten liegen.
// WHY: "m statt n" (Nachbartaste, Finger nah an der Grenze) ist ein wahrscheinlicherer Tippfehler als "m statt q";
//     die reine Anzahl Tippfehler unterscheidet das nicht.
// WHY Tasten-Einheiten statt Pixel: unabhängig von Bildschirm und Tastaturgröße; 1 = Mitte der Nachbartaste.
package io.github.martin27222.mboard.core

import kotlin.math.hypot

/** Punkt auf der Tastatur: [x] in Tastenbreiten, [y] in Tastenhöhen. */
data class KeyPoint(val x: Double, val y: Double)

/**
 * [points]: Fingerpunkt je getipptem Zeichen, wie Tastatur und Tipp-Ort-Faktor ihn sehen (nach Abzug des Finger-Versatzes);
 *     null = unbekannt (z.B. Zeichen aus dem Aufklapp-Menü einer Taste).
 * [keys]: Mitte der Taste je Buchstabe (klein); Buchstaben ohne eigene Taste fehlen.
 * [offsets]: abgezogener Versatz je Zeichen ([FingerOffsets]); [OffsetEstimate.NONE] = keiner, null/fehlend = Rohpunkt unbekannt.
 */
class TouchInput(
    val points: List<KeyPoint?>,
    val keys: Map<Char, KeyPoint>,
    val offsets: List<OffsetEstimate?> = emptyList(),
    val posture: Posture = Posture.PORTRAIT,
) {
    /** Abstand vom Fingerpunkt des [typedIndex]-ten Zeichens zur Mitte der Taste [meant], in Tasten; null = unbekannt. */
    fun distance(typedIndex: Int, meant: Char): Double? {
        val point: KeyPoint = points.getOrNull(typedIndex) ?: return null
        val key: KeyPoint = keys[meant] ?: return null
        return hypot(point.x - key.x, point.y - key.y)
    }

    /** Rohpunkt (vor Abzug des Versatzes) des [typedIndex]-ten Zeichens; null = unbekannt.  WHY: gelernt wird nur aus Rohpunkten. */
    fun raw(typedIndex: Int): KeyPoint? {
        val point: KeyPoint = points.getOrNull(typedIndex) ?: return null
        val offset: OffsetEstimate = offsets.getOrNull(typedIndex) ?: return null
        return KeyPoint(point.x + offset.x, point.y + offset.y)
    }
}
