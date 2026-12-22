plugins {
    id("amc.feature")
}

kotlin {
    androidLibrary { namespace = "com.amc.settings" }
    iosFramework("featureSettingsKit")
    sourceSets {
        commonMain.dependencies {
            implementation(libs.ui.tooling.preview)
            implementation(project(":core:automation"))
            implementation(project(":core:persistence"))
        }
        jvmTest.dependencies {
            implementation(compose.desktop.uiTestJUnit4)
        }
    }
}
