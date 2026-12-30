plugins {
    id("handwrite.android.library")
    id("handwrite.android.compose")
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.xsgovo.handwrite.feature.editor"
}

dependencies {
    implementation(project(":document"))
    implementation(project(":rendering"))
    implementation(project(":designsystem"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.bundles.compose)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.ink.authoring.compose)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.hilt.android)
    debugImplementation(libs.androidx.compose.ui.tooling)
    ksp(libs.hilt.compiler)

    testImplementation(libs.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
}
