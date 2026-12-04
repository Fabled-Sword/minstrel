plugins {
    alias(libs.plugins.android.application) apply false
    // kotlin-android NOT registered: AGP 9 built-in Kotlin + KSP 2.3.x
    // covers the Kotlin compilation path. Language-level Kotlin compiler
    // plugins (serialization, compose-compiler) are still applied
    // explicitly per module.
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.ktlint) apply false
    alias(libs.plugins.detekt) apply false
}
