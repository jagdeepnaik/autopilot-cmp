plugins {
    id("amc.kmp-library")
    alias(libs.plugins.serialization)
}

// AutoPilot's top-level destinations and how they are saved. The marker types (RouteTopLevel, RouteStart, RouteFlow)
// and the navigation machinery are reusable and stay in core:ui.
kotlin {
    androidLibrary {
        namespace = "com.amc.autopilot.navigation"
    }

    iosFramework("autopilotNavigationKit")

    sourceSets {
        commonMain {
            dependencies {
                implementation(libs.kotlin.stdlib)
                implementation(libs.kotlinx.serialization.core)
                api(project(":core:ui"))
            }
        }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
            }
        }
    }
}
