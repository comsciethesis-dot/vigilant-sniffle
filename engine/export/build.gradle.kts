// MP4 export (Milestone 2 Part C): every frame drawn by the preview's own Compositor.renderFrame into
// the H.264 encoder's input surface, the preview's own mixer into an AAC encoder, MediaMuxer to a temp
// file, then a copy to the owner's chosen destination; run by a mediaProcessing foreground service.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.vedit.engine.export"
}

dependencies {
    api(project(":core:model"))
    api(project(":engine:render"))
    api(project(":engine:audio"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)

    androidTestImplementation(project(":core:project"))
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
