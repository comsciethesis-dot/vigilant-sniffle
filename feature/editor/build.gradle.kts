// The landscape editor (Milestone 2): timeline, track headers, media panel and still-frame preview.
import java.time.Duration

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.vedit.feature.editor"
    buildFeatures { compose = true }
    // The editor UI tests render the real screen on the JVM with Robolectric.
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation(project(":core:ui"))
    implementation(project(":core:data"))
    implementation(project(":engine:media"))
    // MediaLibrary (import and missing-media checks) and its import report dialog.
    implementation(project(":feature:media"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.compose.ui.test.manifest)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.room.runtime)
    testImplementation(libs.datastore.preferences)
}

// The Robolectric UI tests drive real coroutines and threads; a hang must fail the build, not stall CI.
tasks.withType<Test>().configureEach {
    timeout.set(Duration.ofMinutes(15))
}
