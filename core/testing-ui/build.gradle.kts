plugins {
    id("amc.kmp-library")
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

// The picture-test harness: capture a Compose window as a picture, compare it with the saved one and record it. It is
// JVM only (the desktop Compose test); Android and iOS builds get an empty module. An app's own scenes and fake data
// stay in the app's modules.

kotlin {
    androidLibrary {
        namespace = "com.amc.testing.ui"
    }

    iosFramework("coreTestingUiKit")

    sourceSets {
        jvmMain {
            dependencies {
                implementation(libs.kotlin.stdlib)
                implementation(compose.runtime)
                api(compose.desktop.uiTestJUnit4)
                api(libs.kotlin.test)
                api(project(":core:shell"))
            }
        }
        jvmTest {
            dependencies {
                implementation(compose.foundation)
                implementation(compose.desktop.currentOs)
            }
        }
    }
}
