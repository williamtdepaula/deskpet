plugins {
    id("pet.kmp.library")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

kotlin {
    sourceSets {
        commonMain.dependencies {
            listOf("compose-runtime", "compose-foundation", "compose-ui", "compose-material3", "lifecycle-viewmodel")
                .forEach { implementation(libs.findLibrary(it).get()) }
        }
    }
}
