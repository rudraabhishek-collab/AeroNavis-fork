plugins {
    kotlin("jvm")
    id("org.jetbrains.kotlin.plugin.compose")
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    sourceSets.test { kotlin.srcDir("src/ui/kotlin") }
}
java { targetCompatibility = JavaVersion.VERSION_17 }

dependencies {
    compileOnly("org.jetbrains.compose.runtime:runtime-desktop:1.8.2")
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.compose.material3:material3-desktop:1.8.2")
    testImplementation("org.jetbrains.compose.ui:ui-desktop:1.8.2")
}

tasks.test {
    systemProperty("java.awt.headless", "true")
    testLogging.showStandardStreams = true
}
