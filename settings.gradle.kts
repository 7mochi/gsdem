pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

rootProject.name = "gsdem"

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

include(
    ":audio",
    ":cli",
    ":dem",
    ":gamedata",
    ":playback",
    ":render",
    ":ui",
)
