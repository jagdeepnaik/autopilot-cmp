plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.androidLint)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    // Serializable routes and Cosmos's JSON.
    alias(libs.plugins.serialization)
}

// The phone app's monitor (owner decision, 1 December 2026): SMY progress for every AutoPilot account, and Q&A review
// for reviewers, over AutoPilot's own namespace on Cosmos. Shown on Android and iOS; desktop keeps the routines.
kotlin {
    androidLibrary { namespace = "com.jagdeep.monitor"; compileSdk = libs.versions.android.compileSdk.get().toInt(); minSdk = libs.versions.android.minSdk.get().toInt() }
    iosArm64 { binaries.framework { baseName = "featureMonitorKit" } }
    iosSimulatorArm64 { binaries.framework { baseName = "featureMonitorKit" } }
    jvm()
    sourceSets {
        commonMain.dependencies {
            implementation(libs.kotlin.stdlib)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.kotlinx.datetime)
            implementation(libs.androidx.lifecycle.viewmodelCompose)
            implementation(libs.androidx.lifecycle.runtimeCompose)
            implementation(project(":core:ui"))
            implementation(project(":feature:shared"))
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
        jvmTest.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.kotlinx.coroutinesSwing)
        }
    }
}
