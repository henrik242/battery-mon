plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

buildscript {
    dependencies {
        // Override the Kotlin version bundled with AGP
        classpath(libs.kotlin.gradle.plugin)
    }
}
