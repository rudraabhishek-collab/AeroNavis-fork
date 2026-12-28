plugins {
    // Keep AGP and the JVM storage module on one Kotlin plugin classloader.
    id("com.android.application") apply false
    id("com.android.library") apply false
    id("org.jetbrains.kotlin.plugin.compose") apply false
    kotlin("jvm") version "2.2.10" apply false
}
