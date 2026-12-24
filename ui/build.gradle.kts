plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.spotless)
    application
}

application {
    mainClass = "io.github.nanamochi.gsdem.ui.lwjgl3.Lwjgl3Launcher"
    applicationDefaultJvmArgs +=
        listOf(
            "--enable-native-access=ALL-UNNAMED",
            "--add-exports=java.base/jdk.internal.misc=ALL-UNNAMED",
            "--sun-misc-unsafe-memory-access=deny",
        )
}

sourceSets {
    main { resources.srcDir(rootProject.file("assets")) }
}

tasks.named<JavaExec>("run") {
    workingDir = rootProject.file("assets")
    jvmArgs =
        listOf(
            "--enable-native-access=ALL-UNNAMED",
            "--add-exports=java.base/jdk.internal.misc=ALL-UNNAMED",
            "--sun-misc-unsafe-memory-access=deny",
        )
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
    implementation(projects.playback)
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
