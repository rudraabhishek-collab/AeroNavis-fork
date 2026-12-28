plugins { `java-library` }

tasks.withType<JavaCompile>().configureEach { options.release.set(17) }

dependencies {
    implementation("com.google.code.gson:gson:2.11.0")
    testImplementation("junit:junit:4.13.2")
}

// Supply the loopback integration test with the same worker and runtime dependencies as Gradle.
tasks.register<Sync>("preparePackDelivery") {
    from(tasks.jar, configurations.runtimeClasspath)
    into(layout.buildDirectory.dir("pack-delivery"))
}
