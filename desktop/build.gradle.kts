import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.3.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.21"
    // Confira a versão compatível com o Kotlin em
    // https://kotlinlang.org/docs/multiplatform/compose-compatibility-and-versioning.html
    id("org.jetbrains.compose") version "1.12.2"
}

repositories {
    google()
    mavenCentral()
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
}

compose.desktop {
    application {
        mainClass = "MainKt"
        nativeDistributions {
            // Instalador do Windows (o .msi/.exe precisa do WiX Toolset instalado no PC).
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "Lyron Story Teller"
            packageVersion = "1.0.0"
            windows {
                menuGroup = "Lyron"
                shortcut = true
                upgradeUuid = "7d3f2a1e-5b1c-4c8e-9a52-3e6f1c0b8d44"
            }
        }
    }
}
