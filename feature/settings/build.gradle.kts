plugins {
    id("amc.feature")
}

kotlin {
    androidLibrary { namespace = "com.jagdeep.settings" }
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
