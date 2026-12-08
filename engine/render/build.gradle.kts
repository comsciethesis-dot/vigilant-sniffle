// The render engine (Milestone 2 Part B): MediaCodec decoding into SurfaceTexture, the OpenGL ES 3
// compositor with its one Compositor.renderFrame, and the preview renderer. Part C's export reuses it.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.vedit.engine.render"
    // Text layout tests run Android's real text stack in Robolectric with the bundled font assets.
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    api(project(":core:model"))
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
}
