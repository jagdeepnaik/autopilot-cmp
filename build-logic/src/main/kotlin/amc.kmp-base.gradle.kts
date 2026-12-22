// The base of every Kotlin Multiplatform module (Android, iOS arm64 and simulator, desktop JVM): the plugins and the
// set-up each module used to repeat. The shared app module applies it directly; the other modules apply
// amc.kmp-library, which adds Android lint. A module adds its namespace, its framework names (`iosFramework`), its
// tests (`hostTests`, `deviceTests` in AmcLibrary.kt) and its dependencies. The module rules stay in AGENTS.md.

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.kotlin.multiplatform.library")
}

val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")

kotlin {
    androidLibrary {
        compileSdk = catalog.findVersion("android-compileSdk").get().requiredVersion.toInt()
        minSdk = catalog.findVersion("android-minSdk").get().requiredVersion.toInt()
    }

    iosArm64()
    iosSimulatorArm64()
    jvm()
}
