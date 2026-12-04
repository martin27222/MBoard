// MBoard-Kern: reine Entscheidungs- und Lernlogik (Kürzel, Wort-Score, App-Ausnahmen).
// WHY eigenes JVM-Modul statt Ordner in :app: Android-Importe sind hier technisch unmöglich,
// Tests laufen in Sekunden ohne Android/Robolectric (`./gradlew :mboard-core:test`).
// Kotlin-Plugin kommt aus dem buildscript-Classpath der Wurzel (gleiche Version wie :app).
plugins {
    id("org.jetbrains.kotlin.jvm")
}

// WHY 17: gleiche Stufe wie :app (compileOptions dort), sonst lehnt der Android-Build die Klassen ab.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit")
    testImplementation("junit:junit:4.13.2")
}
