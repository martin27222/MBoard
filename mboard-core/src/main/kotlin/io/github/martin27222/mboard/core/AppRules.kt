// Ausnahmen je App: nicht lernen, nicht korrigieren oder beides.
// Exports: AppMode, AppRuleSink, AppRules.  Dependencies: keine.
// WHY Paketname als Schlüssel: die Tastatur kennt nur die App, nicht die Website darin.
package io.github.martin27222.mboard.core

import java.util.concurrent.ConcurrentHashMap

enum class AppMode(val blocksLearning: Boolean, val blocksCorrection: Boolean) {
    NORMAL(false, false),
    NO_LEARN(true, false),
    NO_CORRECT(false, true),
    NO_LEARN_NO_CORRECT(true, true),
}

interface AppRuleSink {
    fun upsert(packageName: String, mode: AppMode)
    fun delete(packageName: String)
}

class AppRules(initial: Map<String, AppMode>, private val sink: AppRuleSink) {
    private val map: ConcurrentHashMap<String, AppMode> = ConcurrentHashMap(initial)

    fun modeFor(packageName: String?): AppMode = packageName?.let { map[it] } ?: AppMode.NORMAL

    /** [AppMode.NORMAL] entfernt die Ausnahme. */
    fun set(packageName: String, mode: AppMode) {
        if (mode == AppMode.NORMAL) {
            if (map.remove(packageName) != null) sink.delete(packageName)
        } else {
            map[packageName] = mode
            sink.upsert(packageName, mode)
        }
    }

    fun snapshot(): Map<String, AppMode> = map.toMap()
}
