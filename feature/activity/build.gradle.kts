plugins {
    id("amc.feature")
}

kotlin {
    androidLibrary { namespace = "com.jagdeep.activity" }
    iosFramework("featureActivityKit")
    sourceSets {
        commonMain.dependencies {
            implementation(project(":core:persistence"))
        }
        jvmTest.dependencies {
            implementation(compose.desktop.uiTestJUnit4)
        }
    }
}
