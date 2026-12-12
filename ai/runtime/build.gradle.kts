// The AI engine (Milestone 7): a mediaProcessing foreground service in its own process (:ai) that imports, checks
// and runs models one job at a time, and the client the app uses to talk to it. A model whose native library ends
// its process, or that runs it out of memory, can't take the editor or an open project with it.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.vedit.ai.runtime"
    // The emulator tests import real sherpa-onnx models. CI downloads them into build/test-models (see
    // .github/workflows/android.yml); without them the model tests are skipped, never faked.
    sourceSets.getByName("androidTest").assets.srcDir("build/test-models")
}

dependencies {
    api(project(":core:model"))
    // AiClient hands out the ModelStore the screens read.
    api(project(":core:project"))
    implementation(project(":ai:speech"))
    implementation(project(":ai:vision"))
    // The speech jobs decode sound with the mixer's reader and write WAV files with the voiceover writer.
    implementation(project(":engine:audio"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    testImplementation(libs.junit)

    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
