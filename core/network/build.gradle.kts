plugins {
    id("amc.kmp-library")
}

kotlin {

    // Target declarations - add or remove as needed below. These define
    // which platforms this KMP module supports.
    // See: https://kotlinlang.org/docs/multiplatform-discover-project.html#targets
    androidLibrary {
        namespace = "com.jagdeep.network"

        hostTests()

        deviceTests()
    }

    // For iOS targets, this is also where you should
    // configure native binary output. For more information, see:
    // https://kotlinlang.org/docs/multiplatform-build-native-binaries.html#build-xcframeworks

    // A step-by-step guide on how to include this library in an XCode
    // project can be found here:
    // https://developer.android.com/kotlin/multiplatform/migrate
    val xcfName = "coreNetworkKit"
    iosArm64 {
        compilations.getByName("main") {
            cinterops {
                val networkStats by creating {
                    defFile(project.file("src/nativeInterop/cinterop/networkStats.def"))
                }
            }
        }
        binaries.framework {
            baseName = xcfName
        }
    }

    iosSimulatorArm64 {
        compilations.getByName("main") {
            cinterops {
                val networkStats by creating {
                    defFile(project.file("src/nativeInterop/cinterop/networkStats.def"))
                }
            }
        }
        binaries.framework {
            baseName = xcfName
        }
    }

    jvm()

    // Source set declarations.
    // Declaring a target automatically creates a source set with the same name. By default, the
    // Kotlin Gradle Plugin creates additional source sets that depend on each other, since it is
    // common to share sources between related targets.
    // See: https://kotlinlang.org/docs/multiplatform-hierarchy.html
    sourceSets {
        commonMain.dependencies {
            implementation(libs.kotlin.stdlib)
            implementation(libs.kotlinx.coroutines.core)
            implementation(project(":core:common"))
        }

        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }

        jvmMain.dependencies {
            implementation(libs.jmdns)
        }

    }

}
