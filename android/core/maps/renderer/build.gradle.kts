plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "org.aeronavis.renderer"
    compileSdk = 36
    defaultConfig {
        applicationId = "org.aeronavis.renderer"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.08.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("org.maplibre.gl:android-sdk:11.13.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.maplibre.compose:maplibre-compose:0.11.0")
    testImplementation("junit:junit:4.13.2")
}

tasks.withType<Test>().configureEach {
    inputs.dir("src/main/assets")
}
