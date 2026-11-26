plugins {
    id("pet.kmp.library")
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    sourceSets {
        val desktopMain by getting {
            dependencies {
                implementation(projects.core.domain)
                implementation(libs.jna)
                implementation(libs.serialization.json)
            }
        }
        val desktopTest by getting {
            dependencies { implementation(projects.core.domain) }
        }
    }
}
