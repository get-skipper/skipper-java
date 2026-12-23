plugins { id("com.android.application") }

val skipperVersion = providers.gradleProperty("skipperVersion").getOrElse("1.5.0")

android {
    namespace = "com.example"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.example"
        minSdk = 24
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
}

dependencies {
    androidTestImplementation("io.getskipper:skipper-android:$skipperVersion")
    androidTestImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}

// --- Skipper: copy this block into your app module ---
val skipperCli: Configuration by configurations.creating
dependencies { skipperCli("io.getskipper:skipper-core:$skipperVersion") }

val skipperResources = layout.buildDirectory.dir("skipper")

// Before the build: read the spreadsheet and put the disabled tests into the test APK.
val skipperExport = tasks.register<JavaExec>("skipperExport") {
    classpath = skipperCli
    mainClass = "io.getskipper.core.SkipperCli"
    args("export", skipperResources.get().asFile.path)
    outputs.upToDateWhen { false }
}
android.sourceSets.getByName("androidTest").resources.srcDir(skipperResources.get().asFile)
tasks.matching { it.name.matches(Regex("process.*AndroidTestJavaRes")) }.configureEach {
    dependsOn(skipperExport)
}

// After the tests: add the ones that ran to the spreadsheet (needs SKIPPER_MODE=sync).
tasks.register<JavaExec>("skipperSync") {
    classpath = skipperCli
    mainClass = "io.getskipper.core.SkipperCli"
    args("sync", layout.buildDirectory.dir("outputs/androidTest-results/connected").get().asFile.path)
}
