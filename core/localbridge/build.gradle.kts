plugins {
    id("amc.kmp-library")
}

kotlin {
    androidLibrary {
        namespace = "com.jagdeep.localbridge"
    }

    iosFramework("coreLocalBridgeKit")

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
            }
        }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
            }
        }
    }
}
