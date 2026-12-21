pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositories {
        mavenLocal() // the modules of this repository: ./gradlew publishToMavenLocal
        google()
        mavenCentral()
    }
}
include(":app")
