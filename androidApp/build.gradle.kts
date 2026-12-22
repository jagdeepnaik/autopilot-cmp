plugins {
    id("amc.android-app")
}

// The Android app shell: MainActivity, MainApplication, the manifest, launcher icons, signing and
// the version. Everything the app runs comes from :shared.

dependencies {
    implementation(project(":shared"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.ui.tooling.preview)
    debugImplementation(libs.ui.tooling)
}

val gitCommitCount: Provider<Int> = providers.exec {
    commandLine("git", "rev-list", "--count", "HEAD")
    isIgnoreExitValue = true
}.standardOutput.asText.map { it.trim().toIntOrNull() ?: 0 }

// The release signing set-up (keystore.properties, the Keychain password) is `releaseSigning` in build-logic.
android {
    namespace = "com.jagdeep.autopilot"

    defaultConfig {
        applicationId = libs.versions.androidApplicationId.get()
        // Android's build number is the commit count, the same number ./dev publish records as the release's build,
        // so every release installs over the one before. The catalog value is the fallback outside a Git checkout.
        versionCode = gitCommitCount.orNull?.takeIf { it > 0 } ?: libs.versions.versionCode.get().toInt()
        versionName = libs.versions.versionName.get()
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
        }
    }
    releaseSigning(project)
}
