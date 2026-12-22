plugins {
    `kotlin-dsl`
}

// The plugins the convention plugins configure are compile-only: the main build loads them once (its root
// build.gradle.kts, `apply false`) and the convention plugins use that copy, so a plugin is never loaded twice.
dependencies {
    compileOnly("org.jetbrains.kotlin:kotlin-gradle-plugin:${libs.versions.kotlin.asProvider().get()}")
    compileOnly("org.jetbrains.kotlin:compose-compiler-gradle-plugin:${libs.versions.kotlin.asProvider().get()}")
    compileOnly("org.jetbrains.kotlin:kotlin-serialization:${libs.versions.kotlin.asProvider().get()}")
    compileOnly("com.android.tools.build:gradle:${libs.versions.agp.get()}")
    compileOnly("org.jetbrains.compose:compose-gradle-plugin:${libs.versions.composeMultiplatform.get()}")
    compileOnly(
        "org.jetbrains.compose.hot-reload:hot-reload-gradle-plugin:${libs.versions.composeHotReload.get()}",
    )
}
