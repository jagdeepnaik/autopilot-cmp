plugins {
    id("amc.kmp-library")
    alias(libs.plugins.serialization)
}

// AutoPilot's AMC client: the HTTP contract of /api/apps/autopilot/v1 (docs/shared), its wire models and the Ktor
// implementation. Each app supplies the engine. Sync rules and storage stay in feature:home.
kotlin {
    androidLibrary {
        namespace = "com.amc.autopilot.network"
    }

    iosFramework("autopilotNetworkKit")

    sourceSets {
        commonMain {
            dependencies {
                implementation(libs.kotlin.stdlib)
                api(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.core)
                implementation(libs.kotlinx.serialization.json)
                implementation(libs.ktor.client.core)
                implementation(project(":core:common"))
            }
        }

        // Gzip for run-log uploads, shared by the desktop and Android builds.
        jvmMain { kotlin.srcDir("src/jvmAndAndroidMain/kotlin") }
        androidMain { kotlin.srcDir("src/jvmAndAndroidMain/kotlin") }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
            }
        }

        jvmTest {
            dependencies {
                implementation(libs.ktor.client.mock)
            }
        }
    }
}
