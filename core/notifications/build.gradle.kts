plugins {
    id("amc.kmp-library")
}

kotlin {
    androidLibrary {
        namespace = "com.jagdeep.notifications"

        hostTests()

        deviceTests()
    }

    iosFramework("coreNotificationsKit")

    sourceSets {
        commonMain {
            dependencies {
                implementation(libs.kotlin.stdlib)

                implementation(project(":core:common"))
            }
        }

        androidMain {
            dependencies {
                implementation(libs.androidx.core.ktx)
            }
        }

        jvmMain {
            dependencies {
            }
        }

        iosMain {
            dependencies {
            }
        }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
            }
        }

        getByName("androidDeviceTest") {
            dependencies {
                implementation(libs.androidx.runner)
                implementation(libs.androidx.core)
                implementation(libs.androidx.testExt.junit)
            }
        }
    }
}
