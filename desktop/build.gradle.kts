import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.3.21"
    kotlin("plugin.serialization") version "2.3.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.21"
    // Confira a versão compatível com o Kotlin em
    // https://kotlinlang.org/docs/multiplatform/compose-compatibility-and-versioning.html
    id("org.jetbrains.compose") version "1.12.2"
}

repositories {
    google()
    mavenCentral()
}

// O app de Windows compila o MESMO código-fonte do app Android (sem copiar), menos os arquivos que são só do Android
// (a casca MainActivity, os minigames como Activities, o Firebase e as partes "...Android.kt" da camada de plataforma).
// No lugar deles entra desktop/src/main/kotlin/PlatformDesktop.kt, com as mesmas funções.
val androidOnlyFiles = listOf(
    "**/PlatformAndroid.kt",
    "**/NotificationsAndroid.kt",
    "**/ExternalFilesAndroid.kt",
    "**/UpdaterAndroid.kt",
    "**/FcmBridge.kt",
    "**/PushService.kt",
    "**/MainActivity.kt",
    "**/MinigameActivities.kt"
)

val mainSourceSet = kotlin.sourceSets.getByName("main")
mainSourceSet.kotlin.srcDir("../app/src/main/java")
mainSourceSet.kotlin.exclude(androidOnlyFiles)
// Imagens e fontes do app Android (res) e a pasta assets viram recursos do app de Windows.
mainSourceSet.resources.srcDir("../app/src/main/res")
mainSourceSet.resources.srcDir("../app/src/main/assets")

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)

    // Mesmas bibliotecas do app Android (app/build.gradle.kts), trocando o motor HTTP do Android pelo CIO.
    implementation(platform("io.github.jan-tennert.supabase:bom:3.9.0"))
    implementation("io.github.jan-tennert.supabase:auth-kt")
    implementation("io.github.jan-tennert.supabase:postgrest-kt")
    implementation("io.github.jan-tennert.supabase:storage-kt")
    implementation("io.ktor:ktor-client-cio:3.2.3")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")

    // org.json e XmlPullParser existem dentro do Android; no PC vêm destas bibliotecas.
    implementation("org.json:json:20250107")
    implementation("net.sf.kxml:kxml2:2.3.0")
    implementation("xmlpull:xmlpull:1.1.3.1")
}

compose.desktop {
    application {
        mainClass = "gui.pgcr.storyteller.MainKt"
        nativeDistributions {
            // Instalador do Windows (o .msi/.exe precisa do WiX Toolset instalado no PC).
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "Lyron Story Teller"
            // Mantenha igual a DESKTOP_APP_VERSION em PlatformDesktop.kt (o atualizador compara as versões).
            packageVersion = "1.0.0"
            includeAllModules = true
            windows {
                menuGroup = "Lyron"
                shortcut = true
                upgradeUuid = "7d3f2a1e-5b1c-4c8e-9a52-3e6f1c0b8d44"
            }
        }
    }
}
