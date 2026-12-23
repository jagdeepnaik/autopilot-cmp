plugins {
    id("amc.kmp-library")
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

// The product-neutral app definition: what every app says about itself once (names, identifiers, look, navigation).
// It knows no product and no feature. The shells that use it stay in the apps for now (decision C06).

kotlin {
    // Every public name of the platform's definition is written out on purpose.
    explicitApi()

    androidLibrary {
        namespace = "com.amc.shell"
    }

    iosFramework("coreShellKit")

    sourceSets {
        commonMain {
            dependencies {
                implementation(libs.kotlin.stdlib)

                // Compose and navigation come through core:ui.
                api(project(":core:ui"))
                api(project(":core:common"))
            }
        }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
            }
        }

        jvmTest {
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation(compose.desktop.uiTestJUnit4)
            }
        }
    }
}
