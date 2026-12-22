plugins {
    id("amc.kmp-library")
    alias(libs.plugins.ksp)
    alias(libs.plugins.androidx.room)
    alias(libs.plugins.serialization)
}

kotlin {

    // Target declarations - add or remove as needed below. These define
    // which platforms this KMP module supports.
    // See: https://kotlinlang.org/docs/multiplatform-discover-project.html#targets
    androidLibrary {
        namespace = "com.jagdeep.persistence"

        lint {
            abortOnError = false
            checkReleaseBuilds = false
            disable += setOf("RestrictedApi", "InvalidPackage")
        }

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

                // Room Database
                api(libs.androidx.room.runtime)
                implementation(libs.androidx.sqlite.bundled)

                // Local
                implementation(project(":core:common"))
                implementation(project(":core:logger"))
            }
        }

        // The secure store's generic part, shared by the desktop and Android builds (iOS has no secure store yet).
        androidMain {
            kotlin.srcDir("src/jvmAndAndroidMain/kotlin")
            dependencies {
                // Room Database
                implementation(libs.androidx.room.sqlite.wrapper)
                implementation(libs.androidx.room.ktx)
            }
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

// Room schemas directory
room {
// Room will generate migration schemas here
    schemaDirectory("$projectDir/schemas")
}

// Room compiler dependencies
dependencies {
// Android
    add("kspAndroid", libs.androidx.room.compiler)

// iOS
    add("kspIosSimulatorArm64", libs.androidx.room.compiler)
    add("kspIosArm64", libs.androidx.room.compiler)

// JVM (Desktop)
    add("kspJvm", libs.androidx.room.compiler)

// If you later add wasm/desktop/native:
// add("kspJvmMain", libs.androidx.room.compiler)
// add("kspWasmJs", libs.androidx.room.compiler)
}
