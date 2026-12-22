plugins {
    id("amc.kmp-library")
    alias(libs.plugins.serialization)
}

kotlin {

    // Target declarations - add or remove as needed below. These define
    // which platforms this KMP module supports.
    // See: https://kotlinlang.org/docs/multiplatform-discover-project.html#targets
    androidLibrary {
        namespace = "com.amc.persistence"

        hostTests()

        deviceTests()
    }

    // For iOS targets, this is also where you should
    // configure native binary output. For more information, see:
    // https://kotlinlang.org/docs/multiplatform-build-native-binaries.html#build-xcframeworks

    iosFramework("corePersistenceKit")

    sourceSets {
        commonMain {
            dependencies {
                implementation(libs.kotlin.stdlib)
                implementation(libs.kotlinx.serialization.json)

                // Datastore
                implementation(libs.androidx.datastore)
                implementation(libs.androidx.datastore.preferences)

                // Local
                implementation(project(":core:common"))
                implementation(project(":core:logger"))
            }
        }

        // The secure store's generic part, shared by the desktop and Android builds (iOS has no secure store yet).
        androidMain {
            kotlin.srcDir("src/jvmAndAndroidMain/kotlin")
        }

        iosMain {
            dependencies {
            }
        }

        jvmMain {
            kotlin.srcDir("src/jvmAndAndroidMain/kotlin")
            dependencies {
                // Windows DPAPI for SystemSecurePreferencesStore.
                implementation(libs.jna.platform)
            }
        }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
            }
        }

        jvmTest {
            dependencies {
                implementation(libs.kotlinx.coroutines.core)
            }
        }

        getByName("androidDeviceTest") {
            dependencies {
                implementation(libs.androidx.runner)
                implementation(libs.androidx.core)
                implementation(libs.androidx.testExt.junit)
            }
        }
    }

}
