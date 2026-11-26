plugins {
    id("pet.kmp.compose")
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(projects.core.domain)
            implementation(libs.serialization.json)
        }
        val desktopMain by getting {
            resources.srcDir(rootProject.layout.projectDirectory.dir("assets"))
            dependencies { implementation(compose.desktop.common) }
        }
        val desktopTest by getting {
            dependencies { implementation(compose.desktop.currentOs) }
        }
    }
}
