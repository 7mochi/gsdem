plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.spotless)
}

dependencies {
    api(libs.gdx)
    api(projects.dem)
    api(projects.gamedata)
    api(projects.simulation)

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.test.junit5)

    testRuntimeOnly(libs.junit.platform.launcher)
}
