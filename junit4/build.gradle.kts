dependencies {
    api(project(":core"))
    compileOnly(libs.junit4)

    testImplementation(libs.junit4)
    testImplementation(libs.junit5.api)
    testImplementation(libs.assertj.core)
    testRuntimeOnly(libs.junit5.engine)
}

publishing {
    publications.named<MavenPublication>("maven") {
        artifactId = "skipper-junit4"
        pom {
            name.set("skipper-junit4")
            description.set("Skipper test-gating framework — JUnit 4 integration (Android unit tests)")
        }
    }
}
