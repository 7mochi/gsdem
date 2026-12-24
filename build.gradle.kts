import com.diffplug.gradle.spotless.SpotlessExtension
import com.diffplug.spotless.LineEnding
import com.diffplug.spotless.kotlin.KtfmtStep
import org.gradle.api.tasks.testing.Test
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.spotless)
}

spotless {
    lineEndings = LineEnding.UNIX

    format("misc") {
        target(".gitignore", "*.md")
        leadingTabsToSpaces(4)
        trimTrailingWhitespace()
        endWithNewline()
    }
}

subprojects {
    repositories {
        mavenCentral()
    }

    plugins.withId("org.jetbrains.kotlin.jvm") {
        extensions.configure<KotlinJvmProjectExtension> {
            jvmToolchain(25)
        }

        tasks.withType<Test>().configureEach {
            useJUnitPlatform()
        }
    }

    plugins.withId("com.diffplug.spotless") {
        extensions.configure<SpotlessExtension> {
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
    }
}
