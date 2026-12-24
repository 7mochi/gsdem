plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.spotless)
    application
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

dependencies {
    implementation(libs.clikt)
    implementation(projects.ui)
}
