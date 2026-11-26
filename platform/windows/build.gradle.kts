plugins {
    id("pet.kmp.library")
}

kotlin {
    sourceSets {
        val desktopMain by getting {
            dependencies {
                implementation(projects.core.domain)
                implementation(libs.jna)
            }
        }
        val desktopTest by getting {
            dependencies { implementation(projects.core.domain) }
        }
    }
}
