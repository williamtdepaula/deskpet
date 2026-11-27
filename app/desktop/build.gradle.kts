import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    id("pet.kmp.compose")
}

kotlin {
    sourceSets {
        val desktopMain by getting {
            dependencies {
                implementation(projects.core.domain)
                implementation(projects.core.data)
                implementation(projects.core.pet)
                implementation(projects.core.assistant)
                implementation(projects.brain.claude)
                implementation(projects.weather.openmeteo)
                implementation(projects.platform.macos)
                implementation(projects.platform.windows)
                implementation(projects.feature.pet)
                implementation(projects.feature.chat)
                implementation(compose.desktop.currentOs)
                implementation(libs.koin.core)
                implementation(libs.coroutines.swing)
            }
        }
        val desktopTest by getting {
            dependencies { implementation(compose.desktop.currentOs) }
        }
    }
}

val onMac = System.getProperty("os.name").startsWith("Mac")

val appResources = layout.buildDirectory.dir("app-resources")

val compileSttHelper by tasks.registering(Exec::class) {
    val source = rootProject.layout.projectDirectory.file("native/stt-helper/main.swift")
    val plist = rootProject.layout.projectDirectory.file("native/stt-helper/Info.plist")
    val output = appResources.map { it.file("macos/stt-helper") }
    // The speech helper is Swift and only exists on macOS.
    onlyIf { onMac }
    inputs.files(source, plist)
    outputs.file(output)
    doFirst { output.get().asFile.parentFile.mkdirs() }
    commandLine(
        "swiftc", "-O", "-target", "arm64-apple-macosx13.0",
        source.asFile.absolutePath,
        "-o", output.get().asFile.absolutePath,
        "-Xlinker", "-sectcreate", "-Xlinker", "__TEXT", "-Xlinker", "__info_plist",
        "-Xlinker", plist.asFile.absolutePath,
    )
}

compose.desktop {
    application {
        mainClass = "pet.app.MainKt"
        jvmArgs += listOf("-Dapple.awt.UIElement=true", "-Xmx256m", "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1")

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi)
            packageName = "DeskPet"
            packageVersion = "1.0.1"
            modules("java.net.http", "java.sql", "jdk.unsupported")
            appResourcesRootDir.set(appResources)
            windows {
                iconFile.set(project.file("icon.ico"))
                menu = true
                shortcut = true
                perUserInstall = true
                // Keeps new versions replacing the installed one.
                upgradeUuid = "6f1c1f0e-5d0a-4f57-9a8e-2b7d3c9a41e2"
            }
            macOS {
                bundleID = "com.twinaxisdigital.deskPet"
                iconFile.set(project.file("icon.icns"))
                entitlementsFile.set(project.file("entitlements.plist"))
                runtimeEntitlementsFile.set(project.file("entitlements.plist"))
                infoPlist {
                    extraKeysRawXml = """
                        <key>LSUIElement</key>
                        <true/>
                        <key>NSMicrophoneUsageDescription</key>
                        <string>O pet usa o microfone para ouvir quando você fala com ele.</string>
                        <key>NSSpeechRecognitionUsageDescription</key>
                        <string>O pet transforma sua voz em texto para entender seus pedidos.</string>
                    """
                }
            }
        }
    }
}

tasks.configureEach {
    if (name == "prepareAppResources") dependsOn(compileSttHelper)
}
