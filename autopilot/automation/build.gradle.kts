plugins {
    id("amc.kmp-library")
}

kotlin {
    androidLibrary {
        namespace = "com.amc.autopilot.automation"
    }

    iosFramework("autopilotAutomationKit")

    sourceSets {
        commonMain {
            dependencies {
                implementation(libs.kotlin.stdlib)
                api(libs.kotlinx.coroutines.core)
                implementation(project(":core:logger"))
            }
        }

        jvmMain {
            dependencies {
                implementation(libs.jna.platform)
            }
        }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
            }
        }
    }
}
