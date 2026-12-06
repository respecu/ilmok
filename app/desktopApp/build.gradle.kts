import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

dependencies {
    implementation(project(":core"))
    implementation(libs.compose.foundation)
    implementation(libs.compose.components.resources)
    implementation(libs.compose.material3)
    implementation(libs.ktor.clientCio)
    implementation(libs.serialization.json)
    implementation(libs.room.runtime)
    implementation(libs.sqlite.bundled)
    implementation(libs.keyring)
    ksp(libs.room.compiler)
    testImplementation(libs.kotlin.testJunit)
    implementation(project(":ui"))

    implementation(libs.compose.ui)
    implementation(libs.kotlinx.coroutinesSwing)

    implementation(libs.compose.uiToolingPreview)
}

ksp { arg("room.schemaLocation", layout.projectDirectory.dir("schemas").asFile.path) }
sourceSets.test { resources.srcDir("schemas") }

compose.desktop {
    application {
        mainClass = "com.darkmatter.ilmok.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "Ilmok"
            packageVersion = "0.1.0"
            macOS { packageVersion = "1.0.0" }
            modules("java.sql", "jdk.unsupported", "java.naming", "java.prefs", "java.management", "java.security.jgss", "jdk.crypto.ec")
        }
    }
}
