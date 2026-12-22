plugins {
    id("amc.feature")
}

kotlin {
    androidLibrary { namespace = "com.jagdeep.home" }
    iosFramework("featureHomeKit")
    sourceSets {
        commonMain.dependencies {
            // The AMC HTTP client (KtorAmcApi); each app supplies the engine.
            implementation(libs.ktor.client.core)
            implementation(project(":core:automation"))
            implementation(project(":core:common"))
            implementation(project(":core:localbridge"))
            implementation(project(":core:logger"))
            implementation(project(":core:persistence"))
        }
        // Gzip for run-log uploads, shared by the desktop and Android builds.
        jvmMain { kotlin.srcDir("src/jvmAndAndroidMain/kotlin") }
        androidMain { kotlin.srcDir("src/jvmAndAndroidMain/kotlin") }
        jvmTest.dependencies {
            implementation(libs.ktor.client.mock)
            implementation(libs.androidx.sqlite.bundled)
            implementation(compose.desktop.uiTestJUnit4)
        }
    }
}
