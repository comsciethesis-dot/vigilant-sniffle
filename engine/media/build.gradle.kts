// Media probing, fingerprints, thumbnails and device capability queries (real Android APIs only).
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.vedit.engine.media"
}

dependencies {
    api(project(":core:model"))
    implementation(libs.androidx.exifinterface)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
