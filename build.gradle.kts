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

dependencies {
    implementation(libs.gdx)
    implementation(libs.gdx.backend.lwjgl3)
    implementation(libs.gdx.freetype)
    implementation(libs.kotlinx.io.core)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.clikt)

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
        targetExclude("build/**", ".gradle/**", ".idea/**")
        ktfmt("0.64").kotlinlangStyle().configure {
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
