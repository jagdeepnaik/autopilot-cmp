import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The Android app shell: the application plugin, Java 11, Compose and the packaging excludes. The shell sets its
// namespace, application ID, version, ABI filters, signing (`releaseSigning` in AmcAndroidApp.kt) and dependencies.

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_11
    }
}

android {
    compileSdk = catalog.findVersion("android-compileSdk").get().requiredVersion.toInt()

    defaultConfig {
        minSdk = catalog.findVersion("android-minSdk").get().requiredVersion.toInt()
        targetSdk = catalog.findVersion("android-targetSdk").get().requiredVersion.toInt()
    }
    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/DEPENDENCIES",
                "META-INF/NOTICE",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/NOTICE.txt",
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
}
