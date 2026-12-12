// Picture models on MediaPipe Tasks (Milestone 7 Part C): image segmentation (background removal), face and object
// detection. Runs only inside the AI engine's own process (:ai:runtime), like the speech models.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.vedit.ai.vision"
}

dependencies {
    api(project(":core:model"))
    api(libs.mediapipe.tasks.vision)

    testImplementation(libs.junit)
}
