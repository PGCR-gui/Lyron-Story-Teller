
import java.util.Properties
import java.io.FileInputStream


plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    kotlin("plugin.serialization") version "2.3.21"
}

// Push (Firebase): só entra no build quando existe google-services.json no módulo app
// (ou em app/ na raiz do projeto). Sem o arquivo o app compila sem baixar nada do Firebase
// (útil no Code On The Go, que usa Maven offline).
val hasFirebase = file("google-services.json").exists() ||
    rootProject.file("app/google-services.json").exists() ||
    rootProject.file("google-services.json").exists()
println(">>> Lyron: Firebase push " + if (hasFirebase) "HABILITADO (google-services.json encontrado)" else "DESABILITADO (sem google-services.json)")
if (hasFirebase) {
    apply(plugin = "com.google.gms.google-services")
}

// Os 2 arquivos que dependem do Firebase (PushService e FcmBridge) têm duas versões em app/push_variants/.
// Antes de compilar, copia a certa para src/main: "firebase" se existir google-services.json, senão "nofirebase".
run {
    val variant = if (hasFirebase) "firebase" else "nofirebase"
    val target = file("src/main/java/gui/pgcr/storyteller")
    listOf("PushService", "FcmBridge").forEach { name ->
        val template = file("push_variants/$variant/$name.kt.txt")
        val destination = File(target, "$name.kt")
        if (template.exists()) {
            val wanted = template.readText()
            if (!destination.exists() || destination.readText() != wanted) {
                destination.writeText(wanted)
                println(">>> Lyron: copiado $name.kt da variante $variant")
            }
        } else {
            println(">>> Lyron: AVISO - template push_variants/$variant/$name.kt.txt não encontrado")
        }
    }
}

val keystorePropsFile = rootProject.file("release.properties")
val keystoreProps = Properties()

if (keystorePropsFile.exists()) {
    keystoreProps.load(FileInputStream(keystorePropsFile))
}

val hasValidSigningProps = keystorePropsFile.exists().also { exists ->
    if (exists) {
        FileInputStream(keystorePropsFile).use { keystoreProps.load(it) }
    }
}.let {
    listOf("storeFile", "storePassword", 
            "keyAlias", "keyPassword").all { key ->
        keystoreProps[key] != null
    }
}


android {
    namespace = "gui.pgcr.storyteller"  
    compileSdk = 37
    // disable linter
    lint {
        checkReleaseBuilds = false
    }

    signingConfigs {
        if (hasValidSigningProps) {
            create("release") {
                storeFile = rootProject.file(keystoreProps["storeFile"] as String)
                storePassword = keystoreProps["storePassword"] as String
                keyAlias = keystoreProps["keyAlias"] as String
                keyPassword = keystoreProps["keyPassword"] as String
            }
        }
    }

    defaultConfig {
        applicationId = "gui.pgcr.storyteller"  
        minSdk = 26  
        targetSdk = 37
        versionCode = 15
        versionName = "0.15"
        
        vectorDrawables { 
            useSupportLibrary = true
        }
    }
    
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17  
        targetCompatibility = JavaVersion.VERSION_17  
    }

    buildTypes {
        release {
            if (hasValidSigningProps) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures {
        
        compose = true
    }
    packaging {
        resources {
            resources.excludes.add("/META-INF/{AL2.0,LGPL2.1}")
            resources.excludes.add("META-INF/kotlinx_coroutines_core.version")

            // The part below is only needed for compose builds.
            // This packaging block is required to solve interdependency conflicts.
            // They arise only when using local maven repo, so I suppose online repos have some way of solving such issues.

            // Caused by: com.android.builder.merge.DuplicateRelativeFileException: 4 files found with path 'commonMain/default/linkdata/module' from inputs:
            // - AndroidIDE\libs_source\gradle\localMvnRepository\androidx\collection\collection\1.4.2\collection-1.4.2.jar
            // - AndroidIDE\libs_source\gradle\localMvnRepository\androidx\lifecycle\lifecycle-common\2.8.7\lifecycle-common-2.8.7.jar
            // - AndroidIDE\libs_source\gradle\localMvnRepository\androidx\annotation\annotation\1.8.1\annotation-1.8.1.jar
            // - AndroidIDE\libs_source\gradle\localMvnRepository\org\jetbrains\kotlinx\kotlinx-coroutines-core\1.7.3\kotlinx-coroutines-core-1.7.3.jar
            // And some others.
            resources.pickFirsts.add("nonJvmMain/default/linkdata/package_androidx/0_androidx.knm")
            resources.pickFirsts.add("nonJvmMain/default/linkdata/root_package/0_.knm")
            resources.pickFirsts.add("nonJvmMain/default/linkdata/module")

            resources.pickFirsts.add("nativeMain/default/linkdata/root_package/0_.knm")
            resources.pickFirsts.add("nativeMain/default/linkdata/module")

            resources.pickFirsts.add("commonMain/default/linkdata/root_package/0_.knm")
            resources.pickFirsts.add("commonMain/default/linkdata/module")
            resources.pickFirsts.add("commonMain/default/linkdata/package_androidx/0_androidx.knm")

            resources.pickFirsts.add("META-INF/kotlin-project-structure-metadata.json")

            resources.merges.add("commonMain/default/manifest")
            resources.merges.add("nonJvmMain/default/manifest")
            resources.merges.add("nativeMain/default/manifest")
        }
    }
    
    configurations.all {
        resolutionStrategy {
            // Keep Kotlin stdlib aligned with the Kotlin/Compose compiler plugin version
            force("org.jetbrains.kotlin:kotlin-stdlib:2.3.21")
            force("org.jetbrains.kotlin:kotlin-stdlib-jdk7:2.3.21")
            force("org.jetbrains.kotlin:kotlin-stdlib-jdk8:2.3.21")
    
            // Force specific AndroidX versions to avoid conflicts
            force("androidx.collection:collection:1.7.0")
            force("androidx.annotation:annotation:1.11.0")
            force("androidx.core:core-ktx:1.19.1")
            force("androidx.lifecycle:lifecycle-runtime-ktx:2.11.0")
            force("androidx.collection:collection-ktx:1.7.0")
        }
    }
}

tasks.withType<JavaCompile> {
    options.compilerArgs.add("-Xlint:deprecation")
}


kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.fromTarget("17"))
    }
}

dependencies {

    implementation(platform(libs.androidx.compose.bom))

    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.ui)
    implementation(libs.androidx.core.ktx)
    debugImplementation(libs.androidx.ui.test.manifest)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.collection.ktx)
    debugImplementation(libs.androidx.ui.tooling)
    implementation(libs.androidx.material3)
    // Exclude older conflicting version from transitive dependencies
    // Again this arises only when using a local maven repo. Most probably because it lacks flexibility of online one.
    // We can run some gradle:app dependency commands to compare the results for online and offline maven repo later.
    // Use the project Kotlin stdlib and exclude legacy jdk7/jdk8 artifacts
    implementation(libs.kotlin.stdlib) {
      exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib-jdk7")
      exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib-jdk8")
    }

    // Supabase (publishable key)
    implementation(platform("io.github.jan-tennert.supabase:bom:3.9.0"))
    implementation("io.github.jan-tennert.supabase:auth-kt")
    implementation("io.github.jan-tennert.supabase:postgrest-kt")
    implementation("io.github.jan-tennert.supabase:storage-kt")
    implementation("io.ktor:ktor-client-android:3.2.3")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")

    // Push (Firebase Cloud Messaging): só com app/google-services.json
    if (hasFirebase) {
        implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
        implementation("com.google.firebase:firebase-messaging")
    }
}
