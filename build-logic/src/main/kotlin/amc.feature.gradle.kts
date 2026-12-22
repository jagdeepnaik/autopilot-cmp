// A feature module: one product area, a Compose Multiplatform library on every target. It brings Compose, the
// serialization plugin and the libraries and test helpers every feature uses, plus `core:ui` and `feature:shared`. A
// feature adds its namespace, its framework name (`iosFramework`) and the rest of its dependencies.

plugins {
    id("amc.kmp-library")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")

fun lib(name: String) = catalog.findLibrary(name).get()

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                implementation(lib("kotlin-stdlib"))
                implementation(lib("kotlinx-coroutines-core"))
                implementation(lib("kotlinx-serialization-json"))
                implementation(lib("kotlinx-datetime"))
                implementation(lib("androidx-lifecycle-viewmodelCompose"))
                implementation(project(":core:ui"))
                implementation(project(":feature:shared"))
            }
        }

        commonTest {
            dependencies {
                implementation(lib("kotlin-test"))
                implementation(lib("kotlinx-coroutines-test"))
            }
        }

        jvmTest {
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation(lib("kotlinx-coroutinesSwing"))
                implementation(project(":core:testing-ui"))
            }
        }
    }
}
