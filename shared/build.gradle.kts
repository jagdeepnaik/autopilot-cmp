plugins {
    id("amc.kmp-base")
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.serialization)
}

// The shared app: everything the Android, iOS and desktop apps run. androidApp and desktopApp hold
// only their platform entry points and packaging; the iOS app links the "Shared" framework.

// amc/amc.properties: the AMC Q&A sync address, from the version catalog's amcUrl
// (or -PamcUrl=…), so the address is set in exactly one place.
val amcUrl = providers.gradleProperty("amcUrl").orElse(libs.versions.amcUrl.get())
val generateAmcConfig by tasks.registering {
    val url = amcUrl
    val output = layout.buildDirectory.dir("generated/amc-config")
    inputs.property("amcUrl", url)
    outputs.dir(output)
    doLast {
        output.get().file("amc/amc.properties").asFile.apply {
            parentFile.mkdirs()
            writeText("url=${url.get()}\n")
        }
    }
}

val desktopVersion = rootProject.extra["desktopVersion"] as String
val desktopBuildIdentity = rootProject.extra["desktopBuildIdentity"] as String

// MobileBuildInfo.kt: the phone apps' build identity (for Android's update check) and the AMC address.
// Desktop reads both from launcher properties and resources instead.
val generateMobileBuildInfo by tasks.registering {
    val identity = desktopBuildIdentity
    val url = amcUrl
    val output = layout.buildDirectory.dir("generated/mobile-build-info")
    inputs.property("identity", identity)
    inputs.property("amcUrl", url)
    outputs.dir(output)
    doLast {
        output.get().file("com/amc/autopilot/platform/MobileBuildInfo.kt").asFile.apply {
            parentFile.mkdirs()
            writeText(
                "package com.amc.autopilot.platform\n\ninternal object MobileBuildInfo {\n    const val BUILD_IDENTITY = \"$identity\"\n    const val AMC_URL = \"${url.get()}\"\n}\n",
            )
        }
    }
}

kotlin {
    androidLibrary {
        namespace = "com.amc.autopilot.shared"
        // Package the Compose resources (the app logo) into the Android app.
        androidResources {
            enable = true
        }
    }

    listOf(iosArm64(), iosSimulatorArm64()).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "Shared"
            isStatic = true
            binaryOption("bundleId", "com.jagdeep.autopilot.shared")
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.kotlin.stdlib)
            implementation(libs.components.resources)
            // Coroutines
            implementation(libs.kotlinx.coroutines.core)
            // Lifecycle
            implementation(libs.androidx.lifecycle.viewmodelCompose)
            implementation(libs.androidx.lifecycle.runtimeCompose)
            // Serialization
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.kotlinx.serialization.core)
            // Persistence
            implementation(libs.androidx.datastore)
            implementation(libs.androidx.datastore.preferences)
            // UI Preview
            implementation(libs.ui.tooling.preview)
            implementation(libs.material.icons.extended)

            // Local Core
            implementation(project(":autopilot:automation"))
            implementation(project(":core:common"))
            implementation(project(":autopilot:database"))
            implementation(project(":autopilot:localbridge"))
            implementation(project(":autopilot:network"))
            implementation(project(":autopilot:navigation"))
            implementation(project(":core:shell"))
            implementation(project(":core:logger"))
            implementation(project(":core:persistence"))
            implementation(project(":core:ui"))
            // Features
            implementation(project(":feature:activity"))
            implementation(project(":feature:home"))
            implementation(project(":feature:monitor"))
            implementation(project(":feature:settings"))
            implementation(project(":feature:shared"))
        }

        androidMain.dependencies {
            implementation(libs.ui.tooling.preview)
            implementation(libs.androidx.activity.compose)
            implementation(libs.androidx.core.ktx)
            // AMC sign-in: the platform's HTTPS engine for feature:home's client.
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.android)
        }

        jvmMain.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.kotlinx.coroutinesSwing)
            // Windows title bar colours (DWM).
            implementation(libs.jna.platform)
            // AMC Q&A sync: the HTTPS engine for feature:home's client.
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.cio)
        }

        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }

        jvmTest.dependencies {
            implementation(compose.desktop.uiTestJUnit4)
            // QaImportSourceKeysTest reads the Q&A files the build script writes to private/qa (AMC imports them).
            implementation(libs.androidx.sqlite.bundled)
        }
        jvmMain { resources.srcDir(generateAmcConfig) }
        androidMain { kotlin.srcDir(generateMobileBuildInfo) }
        iosMain {
            kotlin.srcDir(generateMobileBuildInfo)
            dependencies {
                // AMC sign-in: the platform's HTTPS engine for feature:home's client.
                implementation(libs.ktor.client.core)
                implementation(libs.ktor.client.darwin)
            }
        }
    }
}

// Tests see both the compact display version and complete SemVer build identity passed to launchers.
tasks.withType<Test>().matching { it.name == "jvmTest" }.configureEach {
    systemProperty("autopilot.version", desktopVersion)
    systemProperty("autopilot.buildIdentity", desktopBuildIdentity)
}
