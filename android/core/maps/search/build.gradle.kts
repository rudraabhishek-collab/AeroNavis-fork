plugins { kotlin("jvm") }

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { targetCompatibility = JavaVersion.VERSION_17 }

dependencies {
    api(project(":core:storage:regions"))
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    implementation("com.google.code.gson:gson:2.11.0")
    testImplementation("junit:junit:4.13.2")
}

tasks.test {
    inputs.file("../../storage/transfer/src/test/resources/pilot.zip")
    inputs.files("../../../../docs/coverage/cases.json", "../../../../docs/coverage/pilot.geojson")
    testLogging.showStandardStreams = true
}

// Run JUnit outside the Gradle test worker so its control socket is unnecessary.
tasks.register<Exec>("offlineTest") {
    dependsOn(tasks.testClasses)
    val runtime = sourceSets.test.get().runtimeClasspath
    inputs.files(runtime)
    doFirst {
        commandLine("/usr/bin/sandbox-exec", "-p", "(version 1)(allow default)(deny network*)",
            "${System.getProperty("java.home")}/bin/java", "-cp", runtime.asPath,
            "org.junit.runner.JUnitCore", "org.aeronavis.maps.search.LocalSearchTest")
    }
}
