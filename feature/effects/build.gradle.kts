// Effects Studio (UI-07, FX-03): every video effect by group, with larger moving tiles, descriptions and settings,
// "Try on my video" and "Add to project".
import java.time.Duration

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.vedit.feature.effects"
    buildFeatures { compose = true }
    // The Studio UI tests render the real screen on the JVM with Robolectric.
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation(project(":core:ui"))
    implementation(project(":core:data"))
    // Probing the picked video for "Try on my video".
    implementation(project(":engine:media"))
    // The effect tiles and the try-on preview: the same effect renderer as the editor and export.
    implementation(project(":engine:render"))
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
    testLogging {
        events("started", "failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
