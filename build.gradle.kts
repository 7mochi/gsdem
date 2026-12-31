import com.diffplug.spotless.LineEnding
import com.diffplug.spotless.kotlin.KtfmtStep
import org.gradle.api.tasks.testing.Test

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.spotless)
    application
}

kotlin {
    jvmToolchain(25)
}

repositories {
    mavenCentral()
}

application {
    mainClass = "io.github.nanamochi.gsdem.cli.MainKt"
    applicationDefaultJvmArgs =
        listOf(
            "--enable-native-access=ALL-UNNAMED",
            "--add-exports=java.base/jdk.internal.misc=ALL-UNNAMED",
            "--sun-misc-unsafe-memory-access=deny",
        )
}

sourceSets {
    main { resources.srcDir("assets") }
}

val javacppPlatform =
    run {
        val os = System.getProperty("os.name").lowercase()
        val arch = System.getProperty("os.arch").lowercase()
        when {
            os.contains("linux") && arch in setOf("amd64", "x86_64") -> "linux-x86_64"
            os.contains("linux") && arch in setOf("aarch64", "arm64") -> "linux-arm64"
            os.contains("mac") && arch in setOf("aarch64", "arm64") -> "macosx-arm64"
            os.contains("mac") && arch in setOf("amd64", "x86_64") -> "macosx-x86_64"
            os.contains("windows") && arch in setOf("amd64", "x86_64") -> "windows-x86_64"
            else -> error("unsupported JavaCPP platform: $os/$arch")
        }
    }

dependencies {
    implementation(libs.gdx)
    implementation(libs.gdx.backend.lwjgl3)
    implementation(libs.gdx.freetype)
    implementation(libs.kotlinx.io.core)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.clikt)
    implementation(libs.javacpp)
    implementation(libs.ffmpeg)
    implementation(libs.lwjgl.egl)

    runtimeOnly(
        "org.bytedeco:ffmpeg:${libs.versions.ffmpeg.get()}:$javacppPlatform"
    )
    runtimeOnly(
        "org.bytedeco:javacpp:${libs.versions.javacpp.get()}:$javacppPlatform"
    )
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

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

spotless {
    lineEndings = LineEnding.UNIX

    format("misc") {
        target(".gitignore", "*.md")
        leadingTabsToSpaces(4)
        trimTrailingWhitespace()
        endWithNewline()
    }

    kotlin {
        target("**/*.kt")
        targetExclude("build/**", ".gradle/**", ".direnv/**", ".idea/**")
        ktfmt("0.65.1").kotlinlangStyle().configure {
            it.setMaxWidth(100)
            it.setRemoveUnusedImports(true)
            it.setTrailingCommaManagementStrategy(
                KtfmtStep.TrailingCommaManagementStrategy.COMPLETE
            )
        }
        trimTrailingWhitespace()
        leadingTabsToSpaces()
        endWithNewline()
    }
}
