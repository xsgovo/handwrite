plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.protobuf) apply false
    alias(libs.plugins.room) apply false
}

val androidModules = listOf(":app", ":editor", ":data", ":rendering", ":designsystem")

tasks.register("verifyLocal") {
    group = "verification"
    description = "Runs all unit tests, Android lint, and debug/release application builds."
    dependsOn(":document:test")
    dependsOn(androidModules.map { "$it:testDebugUnitTest" })
    dependsOn(androidModules.map { "$it:lint" })
    dependsOn(":app:assembleDebug", ":app:assembleRelease")
}
