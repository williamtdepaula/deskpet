plugins {
    id("pet.kmp.library")
    alias(libs.plugins.sqldelight)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(projects.core.domain)
        }
        val desktopMain by getting {
            dependencies { implementation(libs.sqldelight.driver) }
        }
        val desktopTest by getting {
            dependencies { implementation(libs.sqldelight.driver) }
        }
    }
}

sqldelight {
    databases {
        create("PetDatabase") {
            packageName.set("pet.data.db")
        }
    }
}
