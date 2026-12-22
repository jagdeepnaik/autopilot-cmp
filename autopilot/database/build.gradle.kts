plugins {
    id("amc.kmp-library")
    alias(libs.plugins.ksp)
    alias(libs.plugins.androidx.room)
}

// AutoPilot's own database: the Room database (course progress, app usage) and the routine question-and-answer SQLite
// files. The reusable preference stores stay in core:persistence.
kotlin {
    androidLibrary {
        namespace = "com.amc.autopilot.database"

        lint {
            abortOnError = false
            checkReleaseBuilds = false
            disable += setOf("RestrictedApi", "InvalidPackage")
        }
    }

    iosFramework("autopilotDatabaseKit")

    sourceSets {
        commonMain {
            dependencies {
                implementation(libs.kotlin.stdlib)
                implementation(libs.kotlinx.coroutines.core)
                api(libs.androidx.room.runtime)
                implementation(libs.androidx.sqlite.bundled)
                implementation(project(":core:common"))
                implementation(project(":core:logger"))
            }
        }

        androidMain {
            dependencies {
                implementation(libs.androidx.room.sqlite.wrapper)
                implementation(libs.androidx.room.ktx)
            }
        }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
            }
        }

        jvmTest {
            dependencies {
                implementation(libs.kotlinx.coroutines.core)
            }
        }
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    add("kspAndroid", libs.androidx.room.compiler)
    add("kspIosSimulatorArm64", libs.androidx.room.compiler)
    add("kspIosArm64", libs.androidx.room.compiler)
    add("kspJvm", libs.androidx.room.compiler)
}
