// The audio engine (Milestone 2 Part B): decoding to 48 kHz stereo float, the mixer, AudioTrack output
// and the audio master clock. Part C's export reuses the same mixer.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.vedit.engine.audio"
}

dependencies {
    api(project(":core:model"))
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
}
