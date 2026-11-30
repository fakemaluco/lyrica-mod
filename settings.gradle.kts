pluginManagement {
    repositories {
        maven("https://maven.fabricmc.net/")
        gradlePluginPortal()
        mavenCentral()
    }
}

rootProject.name = "lyrica"
include(
    ":core:protocol",
    ":core:engine",
    ":versions:1.21.1",
    ":versions:1.21.11",
    ":versions:26.2",
    ":versions:26.3",
)
