plugins {
    id("amc.kmp-library")
}

kotlin {
    androidLibrary {
        namespace = "com.jagdeep.automation"
    }

    iosFramework("coreAutomationKit")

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
