import java.security.MessageDigest

// Speech models on sherpa-onnx (Milestone 7): loading imported models by their manifest. Runs only inside the AI
// engine's own process (:ai:runtime), because a model the native library can't use may end that process.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.vedit.ai.speech"
}

// The sherpa-onnx AAR is fetched from its GitHub release (settings.gradle.kts) and checked against this SHA-256
// before any build uses it, so a changed file on the release page can't slip in (DEPENDENCIES.md).
val sherpaAarSha256 = "1a0408dd0b315e20c2f7a340476c56e5581e923f44e0dc38e9f7750640905efc"
val sherpaAar: Configuration by configurations.creating { isTransitive = false }

dependencies {
    api(project(":core:model"))
    api(variantOf(libs.sherpa.onnx) { artifactType("aar") })
    sherpaAar(variantOf(libs.sherpa.onnx) { artifactType("aar") })

    testImplementation(libs.junit)
}

val verifySherpaOnnx = tasks.register("verifySherpaOnnxAar") {
    group = "verification"
    description = "Fails if the downloaded sherpa-onnx AAR is not the pinned file."
    val files: FileCollection = sherpaAar
    val expected = sherpaAarSha256
    inputs.files(files)
    doLast {
        val f = files.singleFile
        val sha = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
        if (sha != expected) throw GradleException("sherpa-onnx AAR ${f.name} has SHA-256 $sha, expected $expected")
        logger.lifecycle("sherpa-onnx AAR checksum OK ($sha)")
    }
}
tasks.named("preBuild") { dependsOn(verifySherpaOnnx) }
