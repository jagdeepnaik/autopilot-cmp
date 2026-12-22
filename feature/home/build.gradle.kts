plugins {
    id("amc.feature")
}

kotlin {
    androidLibrary { namespace = "com.amc.home" }
    iosFramework("featureHomeKit")
    sourceSets {
        commonMain.dependencies {
            implementation(project(":autopilot:automation"))
            implementation(project(":core:common"))
            implementation(project(":autopilot:database"))
            implementation(project(":autopilot:localbridge"))
            implementation(project(":autopilot:network"))
            implementation(project(":core:logger"))
            implementation(project(":core:persistence"))
        }
        jvmTest.dependencies {
            implementation(libs.ktor.client.mock)
            implementation(libs.androidx.sqlite.bundled)
            implementation(compose.desktop.uiTestJUnit4)
        }
    }
}
