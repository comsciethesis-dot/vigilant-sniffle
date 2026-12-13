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
        versionCode = 44
        versionCode = 45
        versionName = "0.13.0-style"
        // The phone is arm64 (DEVICE_REPORT.txt). The AI libraries ship native code for four ABIs; only arm64 goes in
        // the APK (the emulator tests run the library modules' own test APKs, which keep x86_64).
        ndk { abiFilters += "arm64-v8a" }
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
    // Dex files are stored compressed (owner decision 2026-12-08, DECISIONS.md). Stored uncompressed,
    // the unshrunk debug dex made the APK 81 MB; the GT 50 Pro refused that build as invalid (cause unconfirmed).
    packaging {
        dex { useLegacyPackaging = true }
        // Native libraries stored compressed too (extracted at install), for the same reason: a smaller APK
        // (DECISIONS.md 2026-12-11 "AI engine process").
        jniLibs { useLegacyPackaging = true }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

// INF-05 / INF-06: every variant's merged manifest is checked before it can be assembled or packaged.
// The build fails if INTERNET appears, if allowBackup is not false, or if cloud backup is not excluded.
androidComponents {
    onVariants { variant ->
        val cap = variant.name.replaceFirstChar { it.uppercase() }
        val merged = variant.artifacts.get(com.android.build.api.artifact.SingleArtifact.MERGED_MANIFEST)
        val rules = layout.projectDirectory.file("src/main/res/xml/data_extraction_rules.xml")
        val report = layout.buildDirectory.file("reports/manifest-policy/${variant.name}.txt")
        val verify = tasks.register("verify${cap}ManifestPolicy") {
            group = "verification"
            description = "Fails if the ${variant.name} merged manifest breaks the offline/no-backup rules."
            inputs.file(merged)
            inputs.file(rules)
            outputs.file(report)
            doLast {
                val problems = ManifestPolicy.verify(merged.get().asFile, rules.asFile)
                val out = report.get().asFile
                out.parentFile.mkdirs()
                out.writeText(if (problems.isEmpty()) "OK\n" else problems.joinToString("\n", postfix = "\n"))
                if (problems.isNotEmpty()) {
                    throw GradleException("Manifest policy violated (${variant.name}):\n - " + problems.joinToString("\n - "))
                }
                logger.lifecycle("Manifest policy OK for ${variant.name}: no INTERNET permission, allowBackup=false, cloud backup excluded.")
            }
        }
        tasks.matching { it.name in setOf("assemble$cap", "package$cap", "bundle$cap", "check") }.configureEach { dependsOn(verify) }
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:data"))
    implementation(project(":core:ui"))
    implementation(project(":feature:projects"))
    implementation(project(":feature:media"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:editor"))
    implementation(project(":feature:effects"))
    implementation(project(":feature:ai"))
    implementation(project(":ai:runtime"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    testImplementation(libs.junit)
}
