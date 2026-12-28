plugins {
    kotlin("jvm")
    id("com.google.devtools.ksp") version "2.2.10-2.0.2"
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { targetCompatibility = JavaVersion.VERSION_17 }

ksp { arg("room.schemaLocation", file("schemas").absolutePath) }

dependencies {
    api(project(":core:storage:transfer"))
    api("androidx.room:room-runtime:2.7.2")
    ksp("androidx.room:room-compiler:2.7.2")
    implementation("androidx.sqlite:sqlite-bundled:2.5.2")
    implementation("com.google.code.gson:gson:2.11.0")
    testImplementation("junit:junit:4.13.2")
}

tasks.test {
    inputs.dir("schemas")
    inputs.file("../transfer/src/test/resources/pilot.zip")
    systemProperty("probe.classpath", sourceSets.test.get().runtimeClasspath.asPath)
}
