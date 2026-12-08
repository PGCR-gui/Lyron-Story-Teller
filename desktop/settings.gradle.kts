// Projeto Gradle SEPARADO do app Android (que continua compilando sozinho, inclusive no Code On The Go).
// Compile este aqui num PC com JDK 17+ (IntelliJ IDEA ou Gradle instalado).
pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "LyronDesktop"
