// Exercise the actual service controller and pilot adapter without an Android SDK.
plugins { kotlin("jvm") }

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    sourceSets.test {
        kotlin.srcDirs("../../release/src", "../../src/main/kotlin", "../../src/debug/kotlin", "../../src/test/kotlin",
            "../../../core/voice/src/main/kotlin", "../../../core/voice/src/test/kotlin",
            "../../../core/fusion/src/main/kotlin", "../../../core/navigation/src/main/kotlin",
            "../../../core/maps/router/src/main/kotlin", "../../../core/sensors/src/main/kotlin")
        kotlin.include("org/aeronavis/app/TripController*.kt", "org/aeronavis/app/PilotGraph.kt",
            "org/aeronavis/app/trip/**", "com/aeronavis/core/fusion/**", "com/aeronavis/core/voice/**",
            "com/aeronavis/core/navigation/**", "com/aeronavis/core/maps/router/**",
            "com/aeronavis/core/sensors/health/HealthModels.kt", "com/aeronavis/core/sensors/health/SensorHealthMonitor.kt",
            "com/aeronavis/core/sensors/timeline/**", "com/aeronavis/core/sensors/capture/CaptureModels.kt")
        resources.srcDir("../../../feature/region-manager/demo")
    }
}
java { targetCompatibility = JavaVersion.VERSION_17 }

dependencies {
    testImplementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation(project(":feature:preview"))
    testImplementation(project(":feature:driving"))
    testImplementation(project(":feature:region-manager"))
    testImplementation("com.google.code.gson:gson:2.11.0")
    testImplementation("junit:junit:4.13.2")
}

tasks.register<Exec>("offlineTest") {
    dependsOn(tasks.testClasses)
    val runtime = sourceSets.test.get().runtimeClasspath
    inputs.files(runtime)
    doFirst {
        commandLine("/usr/bin/sandbox-exec", "-p", "(version 1)(allow default)(deny network*)",
            "${System.getProperty("java.home")}/bin/java", "-cp", runtime.asPath,
            "org.junit.runner.JUnitCore", "org.aeronavis.app.trip.coordinator.TripCoordinatorTest",
            "com.aeronavis.core.voice.MayuraTranslatorTest")
    }
}

// The same hold decision must be exercised by ordinary CI and the offline audit.
tasks.test {
    val eligibility = rootProject.file("../docs/validation/qualification/eligibility_table.json")
    inputs.file(eligibility)
    systemProperty("eligibility", eligibility.absolutePath)
}
