import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework

// `com.vitorpamplona.quartz:quartz`, the umbrella: every Quartz module, as one dependency, and
// QuartzKit.xcframework, the same for Swift. It holds no code of its own: the code is in the
// modules beside it (quartz/core, quartz/nips, ...; AGENTS.md › Layout), each with its own tests.
// The tests here are the ones that need every module installed: the kind registry's sweeps and
// goldens, and the docs' samples. The convention (build-logic, `quartz.kmp-module`) sets the
// targets, the source-set tree, the compiler and publishing.
plugins {
    id("quartz.kmp-module")
}

kotlin {
    // QuartzKit.xcframework is what Swift Package Manager users get: Package.swift at the repo root
    // points at the zip the release workflow attaches to each GitHub release. Dynamic, so the
    // framework carries every native library it links (secp256k1, SQLite) and a Swift app links
    // nothing else. Every module is exported, so Swift sees the whole API as before the split.
    // `assembleQuartzKitReleaseXCFramework` builds it; macOS only.
    val quartzKit = XCFramework("QuartzKit")
    val appleVersion = project.findProperty("VERSION_NAME")?.toString() ?: "0.0.0"

    listOf(iosArm64(), iosSimulatorArm64(), macosArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "QuartzKit"
            isStatic = false
            binaryOption("bundleId", "com.vitorpamplona.quartz")
            binaryOption("bundleShortVersionString", appleVersion)
            binaryOption("bundleVersion", appleVersion)
            // Lets Swift call Quartz's suspend functions from any thread, not just the main one.
            binaryOption("objcExportSuspendFunctionLaunchThreadRestriction", "none")
            export(project(":quartz:core"))
            export(project(":quartz:nips"))
            export(project(":quartz:store"))
            export(project(":quartz:client"))
            export(project(":quartz:server"))
            export(project(":quartz:services"))
            export(project(":quartz:git"))
            export(project(":quartz:namecoin"))
            export(project(":quartz:cashu"))
            export(project(":quartz:concord"))
            export(project(":quartz:buzz"))
            export(project(":quartz:contextvm"))
            export(project(":quartz:community"))
            export(project(":quartz:experimental"))
            quartzKit.add(this)
        }
    }

    // DocSnippetsTest reads the docs whose Kotlin blocks it checks: declare them, so a doc-only
    // change runs the tests again instead of reusing an up-to-date or cached result. The rest of
    // the test tasks' settings are the convention's, as in every module.
    tasks.withType<Test>().configureEach {
        inputs
            .files(
                rootProject.file("README.md"),
                "README.md",
                "CLIENT.md",
                "RELAY.md",
                fileTree("agent-skill") { include("**/*.md") },
            ).withPathSensitivity(PathSensitivity.RELATIVE)
            .withPropertyName("docSnippetSources")
    }

    sourceSets {
        commonMain {
            dependencies {
                api(project(":quartz:core"))
                api(project(":quartz:nips"))
                api(project(":quartz:store"))
                api(project(":quartz:client"))
                api(project(":quartz:server"))
                api(project(":quartz:services"))
                api(project(":quartz:git"))
                api(project(":quartz:namecoin"))
                api(project(":quartz:androidsigner"))
                api(project(":quartz:okhttp"))
                api(project(":quartz:cashu"))
                api(project(":quartz:concord"))
                api(project(":quartz:buzz"))
                api(project(":quartz:contextvm"))
                api(project(":quartz:community"))
                api(project(":quartz:experimental"))

                // What the doc samples use beside Quartz's own API: the modules keep these to themselves.
                implementation(libs.androidx.compose.runtime.annotation)
                implementation(libs.kotlinx.serialization.cbor)
                implementation(libs.schnorr256k1.kotlin)
            }
        }

        jvmTest {
            dependencies {
                // The docs' Ktor client and relay samples (docs/ClientDocSamples.kt and the like)
                implementation(libs.ktor.client.core)
                implementation(libs.ktor.client.cio)
                implementation(libs.ktor.client.websockets)
                implementation(libs.ktor.server.core)
                implementation(libs.ktor.server.netty)
                implementation(libs.ktor.server.websockets)
            }
        }
    }
}
