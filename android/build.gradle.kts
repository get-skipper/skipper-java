dependencies {
    compileOnly(libs.junit4)

    testImplementation(project(":core"))
    testImplementation(libs.junit4)
    testImplementation(libs.junit5.api)
    testImplementation(libs.assertj.core)
    testRuntimeOnly(libs.junit5.engine)
}

// The classes run on the device: no dependency on core (Java 17, Google client libraries)
// and Java 8 bytecode.
tasks.named<JavaCompile>("compileJava") { options.release = 8 }

publishing {
    publications.named<MavenPublication>("maven") {
        artifactId = "skipper-android"
        pom {
            name.set("skipper-android")
            description.set("Skipper test-gating framework — Android instrumented tests")
        }
    }
}
