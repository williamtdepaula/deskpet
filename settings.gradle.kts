pluginManagement {
    includeBuild("build-logic")
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
    }
}

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

rootProject.name = "pet-assistente"

include(
    ":core:domain",
    ":core:data",
    ":core:pet",
    ":core:assistant",
    ":brain:claude",
    ":weather:openmeteo",
    ":platform:macos",
    ":platform:windows",
    ":feature:pet",
    ":feature:chat",
    ":app:desktop",
)
