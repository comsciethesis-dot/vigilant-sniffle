// Pure JVM: manifest, serialization, migrations, atomic saves, backups, .vedit archives, autosave.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

dependencies {
    api(project(":core:model"))
    api(libs.kotlinx.coroutines.core)
    // Unpacking AI model archives (.tar.bz2, .tar.gz), Milestone 7.
    implementation(libs.commons.compress)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
