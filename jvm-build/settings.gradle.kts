// Standalone JVM development build; canonical module scripts and sources.
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { mavenCentral() }
    versionCatalogs {
        create("libs") { from(files("../gradle/libs.versions.toml")) }
    }
}
rootProject.name = "LogicLabs-JVM"
include(":core-circuit", ":core-digital")
project(":core-circuit").projectDir = file("../core-circuit")
project(":core-digital").projectDir = file("../core-digital")

// Separate outputs from the canonical Android/root build.
gradle.beforeProject {
    layout.buildDirectory.set(rootProject.layout.projectDirectory.dir("build/" + name))
}
include(":jvm-bridge", ":jvm-data")
project(":jvm-bridge").projectDir = file("bridge")
project(":jvm-data").projectDir = file("data")
