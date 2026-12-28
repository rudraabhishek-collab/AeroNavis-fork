plugins {
    kotlin("jvm")
    id("com.google.devtools.ksp") version "2.2.10-2.0.2"
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { targetCompatibility = JavaVersion.VERSION_17 }

ksp { arg("room.schemaLocation", file("schemas").absolutePath) }

dependencies {
    api("androidx.room:room-runtime:2.7.2")
    ksp("androidx.room:room-compiler:2.7.2")
    implementation("androidx.sqlite:sqlite-bundled:2.5.2")
    testImplementation("junit:junit:4.13.2")
}
