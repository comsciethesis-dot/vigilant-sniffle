// The portrait editor (Milestone 2): live preview and playback, timeline, track headers, media sheet.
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
    // Live preview and playback (PRV-01..PRV-05, AUD-01, AUD-02).
    implementation(project(":engine:render"))
    implementation(project(":engine:audio"))
    // MP4 export: the sheet, its checks and the progress (EXP-01..EXP-05).
    implementation(project(":engine:export"))
    // MediaLibrary (import and missing-media checks) and its import report dialog.
    implementation(project(":feature:media"))
    // The AI tools (Milestone 7 Part B) send their jobs to the AI engine.
    implementation(project(":ai:runtime"))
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
    // Robolectric's native graphics memory builds up across tests in one JVM (2.8 GB by the 20th class in CI,
    // which then ran out of memory next to the Gradle and Kotlin daemons); a fresh JVM every 4 classes keeps it low.
    forkEvery = 4
    // Each test's start is logged, so a test that never ends is the last one named in the CI log.
    testLogging {
        events("started", "failed", "skipped")
        // The whole failure message and stack in the CI log (the test reports aren't reachable from every machine).
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
