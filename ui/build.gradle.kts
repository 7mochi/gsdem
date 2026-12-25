plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.spotless)
}

sourceSets {
    main { resources.srcDir(rootProject.file("assets")) }
}

dependencies {
    implementation(libs.gdx)
    implementation(libs.gdx.backend.lwjgl3)
    implementation(libs.gdx.freetype)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(projects.audio)
    implementation(projects.dem)
    implementation(projects.gamedata)
    implementation(projects.simulation)
    implementation(projects.render)

    runtimeOnly(
        "com.badlogicgames.gdx:gdx-freetype-platform:${libs.versions.gdx.get()}:natives-desktop"
    )
    runtimeOnly("com.badlogicgames.gdx:gdx-platform:${libs.versions.gdx.get()}:natives-desktop")

    // Forces LWJGL3 to use at least 3.4.3, to avoid warnings on Java 25 and up.
    constraints {
        implementation("org.lwjgl:lwjgl:${libs.versions.lwjgl.get()}")
        implementation("org.lwjgl:lwjgl-glfw:${libs.versions.lwjgl.get()}")
        implementation("org.lwjgl:lwjgl-jemalloc:${libs.versions.lwjgl.get()}")
        implementation("org.lwjgl:lwjgl-openal:${libs.versions.lwjgl.get()}")
        implementation("org.lwjgl:lwjgl-opengl:${libs.versions.lwjgl.get()}")
        implementation("org.lwjgl:lwjgl-stb:${libs.versions.lwjgl.get()}")
    }

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.test.junit5)

    testRuntimeOnly(libs.junit.platform.launcher)
}
