plugins {
    kotlin("jvm")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Isolate UI and repository behavior from the history module's Room processor.
// This harness makes no claim about generated DAO code or on-device storage.
val android = rootProject.projectDir
kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    sourceSets.test {
        for (module in listOf("core/storage/history", "feature/summary")) {
            kotlin.srcDirs(android.resolve("$module/src/main/kotlin"), android.resolve("$module/src/test/kotlin"))
        }
        for (feature in listOf("driving", "diagnostics", "preview", "region-manager")) {
            kotlin.srcDir(android.resolve("feature/$feature/src/ui/kotlin"))
        }
        for (module in listOf("core/voice", "core/fusion", "core/navigation", "core/maps/router")) {
            kotlin.srcDir(android.resolve("$module/src/main/kotlin"))
        }
        kotlin.srcDir(android.resolve("app/src/main/kotlin/org/aeronavis/app/trip"))
        kotlin.srcDir(android.resolve("core/sensors/src/main/kotlin/com/aeronavis/core/sensors/health"))
        kotlin.srcDir(android.resolve("core/sensors/src/main/kotlin/com/aeronavis/core/sensors/timeline"))
        kotlin.srcDir(android.resolve("core/sensors/src/main/kotlin/com/aeronavis/core/sensors/capture"))
        kotlin.exclude("SensorCaptureAdapter.kt", "AndroidThermalAdapter.kt")
        resources.srcDir(android.resolve("feature/summary/src/main/resources"))
    }
}
java { targetCompatibility = JavaVersion.VERSION_17 }

dependencies {
    testImplementation("androidx.sqlite:sqlite-bundled:2.5.2")
    for (feature in listOf("driving", "diagnostics", "preview", "region-manager")) {
        testImplementation(project(":feature:$feature"))
    }
    testImplementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation("com.google.code.gson:gson:2.11.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.compose.material3:material3-desktop:1.8.2")
    testImplementation("org.jetbrains.compose.ui:ui-test-desktop:1.8.2")
    val arch = if (System.getProperty("os.arch") == "aarch64") "arm64" else "x64"
    val platform = when {
        System.getProperty("os.name").startsWith("Mac") -> "macos"
        System.getProperty("os.name").startsWith("Windows") -> "windows"
        else -> "linux"
    }
    testRuntimeOnly("org.jetbrains.skiko:skiko-awt-runtime-$platform-$arch:0.9.4.2")
}

tasks.test {
    systemProperty("java.awt.headless", "true")
}

tasks.register<Exec>("audit") {
    dependsOn(tasks.testClasses)
    val runtime = sourceSets.test.get().runtimeClasspath
    inputs.files(runtime)
    doFirst {
        commandLine("/usr/bin/sandbox-exec", "-p", "(version 1)(allow default)(deny network*)",
            "${System.getProperty("java.home")}/bin/java", "-Djava.awt.headless=true",
            "-cp", runtime.asPath, "org.junit.runner.JUnitCore",
            "org.aeronavis.storage.history.TripHistoryRepositoryTest",
            "org.aeronavis.summary.SummaryControllerTest", "DeviceAudit", "PrivacyAudit")
    }
}
