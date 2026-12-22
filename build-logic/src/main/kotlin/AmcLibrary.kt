import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget

/** Gives every iOS target of this module the framework [name] (`coreCommonKit`), as modules always had. */
fun KotlinMultiplatformExtension.iosFramework(name: String) {
    targets.withType(KotlinNativeTarget::class.java).configureEach {
        binaries.framework {
            baseName = name
        }
    }
}

/** Adds the Android host tests: `commonTest` also runs on the Android host (`testAndroidHostTest`). */
fun KotlinMultiplatformAndroidLibraryTarget.hostTests() {
    withHostTestBuilder {
    }
}

/**
 * Adds the Android device tests (run on a device or emulator, `instrumentationRunner` AndroidJUnitRunner), kept apart
 * from the host tests in the `test` source set tree.
 */
fun KotlinMultiplatformAndroidLibraryTarget.deviceTests() {
    withDeviceTestBuilder {
        sourceSetTreeName = "test"
    }.configure {
        instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
}
