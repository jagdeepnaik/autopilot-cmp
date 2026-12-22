plugins {
    id("amc.feature")
}

kotlin {
    androidLibrary { namespace = "com.jagdeep.monitor" }
    iosFramework("featureMonitorKit")
    sourceSets {
        commonMain.dependencies {
            implementation(libs.androidx.lifecycle.runtimeCompose)
        }
        jvmTest.dependencies {
        }
    }
}
