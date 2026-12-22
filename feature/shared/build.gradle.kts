plugins {
    id("amc.kmp-library")
    alias(libs.plugins.serialization)
}

kotlin {
    androidLibrary {
        namespace = "com.amc.shared"
    }
    iosFramework("featureSharedKit")

    sourceSets {
        commonMain.dependencies {
            implementation(libs.kotlin.stdlib)
            api(libs.kotlinx.coroutines.core)
            api(libs.kotlinx.serialization.core)
            // The in-app update reads AMC's answer about the file (update/AppUpdater.kt).
            implementation(libs.kotlinx.serialization.json)
            api(project(":autopilot:automation"))
            api(project(":autopilot:network"))
            api(project(":autopilot:navigation"))
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
