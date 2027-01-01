plugins {
    `kotlin-dsl`
}

group = "com.xsgovo.handwrite.buildlogic"

dependencies {
    implementation(libs.android.gradle.plugin)
    implementation(libs.compose.gradle.plugin)
}
