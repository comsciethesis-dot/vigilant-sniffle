plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.vedit.studio"

    defaultConfig {
        applicationId = "com.vedit.studio"
        versionCode = 1
        versionName = "0.1.0-m1"
    }

    // One committed, project-specific debug keystore for every build (local and CI), so updates
    // install over the previous version without wiping projects. See CLAUDE.md before changing.
    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("keystore/vedit-debug.keystore")
            storePassword = "vedit-debug"
            keyAlias = "vedit-debug"
            keyPassword = "vedit-debug"
        }
    }
    buildTypes {
        debug { signingConfig = signingConfigs.getByName("debug") }
        release { signingConfig = signingConfigs.getByName("debug") }
    }
    buildFeatures { compose = true }
}

dependencies {
    implementation(project(":core:model"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    testImplementation(libs.junit)
}
