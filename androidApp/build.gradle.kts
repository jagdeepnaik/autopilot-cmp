import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
}

// The Android app shell: MainActivity, MainApplication, the manifest, launcher icons, signing and
// the version. Everything the app runs comes from :shared.

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_11
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.ui.tooling.preview)
    debugImplementation(libs.ui.tooling)
}

// Release signing comes from the git-ignored keystore.properties at the project root (storeFile, keyAlias and either
// keychainService, read from the macOS Keychain, or storePassword/keyPassword). Without it (for example on CI) the
// release APK is built unsigned.
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

// The release key's password, only in the macOS Keychain (~/Projects/AndroidStudio/Keystore/AutoPilot.txt).
val keychainPassword: Provider<String> = providers.exec {
    commandLine("security", "find-generic-password", "-s", keystoreProperties.getProperty("keychainService") ?: "", "-w")
    isIgnoreExitValue = true
}.standardOutput.asText.map { it.trim() }

val gitCommitCount: Provider<Int> = providers.exec {
    commandLine("git", "rev-list", "--count", "HEAD")
    isIgnoreExitValue = true
}.standardOutput.asText.map { it.trim().toIntOrNull() ?: 0 }

android {
    namespace = "com.jagdeep.autopilot"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        applicationId = libs.versions.androidApplicationId.get()
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        // Android's build number is the commit count, the same number ./dev publish records as the release's build,
        // so every release installs over the one before. The catalog value is the fallback outside a Git checkout.
        versionCode = gitCommitCount.orNull?.takeIf { it > 0 } ?: libs.versions.versionCode.get().toInt()
        versionName = libs.versions.versionName.get()
    }
    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/DEPENDENCIES",
                "META-INF/NOTICE",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/NOTICE.txt"
            )
        }
    }
    signingConfigs {
        if (keystoreProperties.isNotEmpty()) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                val password = keystoreProperties.getProperty("storePassword")
                    ?: keychainPassword.get().takeIf { it.isNotEmpty() }
                    ?: error("keystore.properties: no storePassword, and keychainService isn't in the Keychain")
                storePassword = password
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword") ?: password
            }
        }
    }
    buildTypes {
        getByName("release") {
            signingConfigs.findByName("release")?.let { signingConfig = it }
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
}
