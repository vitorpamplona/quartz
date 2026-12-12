import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.TestExecutable
import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework
import org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTest
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest
import org.jetbrains.kotlin.konan.target.Family

// `com.vitorpamplona.quartz:quartz`, the umbrella: every Quartz module, as one dependency, and
// QuartzKit.xcframework, the same for Swift. It holds no code of its own: the code is in the
// modules beside it (quartz/core, quartz/nips, ...; AGENTS.md › Layout), and the whole test suite
// is here, where it sees every module. The convention (build-logic, `quartz.kmp-module`) sets the
// targets, the source-set tree, the compiler and publishing.
plugins {
    id("quartz.kmp-module")
}

kotlin {
    android {
        withHostTest {}

        withDeviceTest {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
    }

    // QuartzKit.xcframework is what Swift Package Manager users get: Package.swift at the repo root
    // points at the zip the release workflow attaches to each GitHub release. Dynamic, so the
    // framework carries every native library it links (secp256k1, SQLite) and a Swift app links
    // nothing else. Every module is exported, so Swift sees the whole API as before the split.
    // `assembleQuartzKitReleaseXCFramework` builds it; macOS only.
    val quartzKit = XCFramework("QuartzKit")
    val appleVersion = project.findProperty("VERSION_NAME")?.toString() ?: "0.0.0"

    listOf(iosArm64(), iosSimulatorArm64(), macosArm64()).forEach { target ->
        if (target.name.startsWith("ios")) {
            // Loopback SOCKS5 server and Security fixtures: test compilations only, so they
            // stay out of the published klib and the public API.
            target.compilations.getByName("test").cinterops.create("appleTestFixtures") {
                definitionFile.set(project.file("src/nativeInterop/cinterop/appleTestFixtures.def"))
            }
        }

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

    // This makes sure that the resource file directory is visible for iOS tests.
    val rootDir = "${projectDir.path}/src/commonTest/resources"

    tasks.withType<Test>().configureEach {
        maxHeapSize = "4g"
        environment("TEST_RESOURCES_ROOT", rootDir)
        // DocSnippetsTest reads the docs whose Kotlin blocks it checks: declare them, so a
        // doc-only change runs the tests again instead of reusing an up-to-date or cached result.
        inputs
            .files(
                rootProject.file("README.md"),
                "README.md",
                "CLIENT.md",
                "RELAY.md",
                fileTree("agent-skill") { include("**/*.md") },
            ).withPathSensitivity(PathSensitivity.RELATIVE)
            .withPropertyName("docSnippetSources")
        // Opt-in gate for ProductionReceiverBenchmark (opens sockets to live
        // relays). `-PprodRelayBench=1` reaches the daemon even when an env
        // var would not survive daemon reuse.
        (project.findProperty("prodRelayBench") as? String)?.let {
            environment("PROD_RELAY_BENCH", it)
        }
        // Opt-in gate for StageThroughputBenchmark: `-PstageBench=1` runs every stage, any
        // other value only the stages whose label contains it.
        (project.findProperty("stageBench") as? String)?.let { systemProperty("stageBench", it) }
        // Opt-in gate for GcPressureBenchmark: `-PgcBench=1`.
        (project.findProperty("gcBench") as? String)?.let { systemProperty("gcBench", it) }
        // Opt-in gate for KindDispatchBenchmark: `-PkindBench=1`.
        (project.findProperty("kindBench") as? String)?.let { systemProperty("kindBench", it) }
        // Re-records KindRegistryGoldenTest's file: `-PkindGoldenWrite=<absolute path>`.
        (project.findProperty("kindGoldenWrite") as? String)?.let { systemProperty("kindGoldenWrite", it) }
        // Forward the negentropy-benchmark corpus size to the test JVM.
        System.getProperty("negBenchN")?.let { systemProperty("negBenchN", it) }
        System.getProperty("followBenchScale")?.let { systemProperty("followBenchScale", it) }
        System.getProperty("tagBenchScale")?.let { systemProperty("tagBenchScale", it) }
        System.getProperty("fsBenchScale")?.let { systemProperty("fsBenchScale", it) }
        System.getProperty("powBenchRounds")?.let { systemProperty("powBenchRounds", it) }
        System.getProperty("fanoutBenchSubs")?.let { systemProperty("fanoutBenchSubs", it) }
        System.getProperty("fanoutBenchEvents")?.let { systemProperty("fanoutBenchEvents", it) }
        System.getProperty("fanoutBenchSubsPerConn")?.let { systemProperty("fanoutBenchSubsPerConn", it) }
        // Opt-in JFR profiling of a benchmark run (-PnegProfile=/tmp/neg.jfr).
        (project.findProperty("negProfile") as? String)?.let {
            jvmArgs("-XX:+FlightRecorder", "-XX:StartFlightRecording=filename=$it,settings=profile,dumponexit=true")
        }
    }

    tasks.withType<KotlinJsTest>().configureEach {
        environment("TEST_RESOURCES_ROOT", rootDir)
    }

    tasks.withType<KotlinNativeTest>().configureEach {
        environment("TEST_RESOURCES_ROOT", rootDir)
        // This is necessary to have the variable propagated on iOS
        environment("SIMCTL_CHILD_TEST_RESOURCES_ROOT", rootDir)
    }

    // A non-standalone test run needs its simulator booted already. CI boots one itself; this
    // boots the test task's device (a name or a UDID) everywhere else, so a plain local
    // `iosSimulatorArm64Test` works. `simctl boot` fails on a device that is already booted,
    // so only `bootstatus` decides the outcome.
    val bootIosTestSimulator =
        tasks.register<Exec>("bootIosTestSimulator") {
            group = "verification"
            description = "Boots the simulator iosSimulatorArm64Test runs on, if it is not booted."
            val device =
                tasks.named<KotlinNativeSimulatorTest>("iosSimulatorArm64Test").flatMap { it.device }
            commandLine("sh", "-c", "xcrun simctl boot \"$1\" 2>/dev/null; xcrun simctl bootstatus \"$1\" -b", "sh")
            argumentProviders.add(CommandLineArgumentProvider { listOf(device.get()) })
        }

    tasks.named<KotlinNativeSimulatorTest>("iosSimulatorArm64Test") {
        // Standalone simctl children cannot reach trustd (SecTrustEvaluateWithError fails
        // with OSStatus -26276). Run in the simulator's normal launchd session for TLS tests.
        standalone.set(false)
        // CI boots one simulator and passes its UDID so the test task cannot select another.
        val testSimulator = providers.gradleProperty("quartz.ios.testSimulator")
        if (testSimulator.isPresent) {
            device.set(testSimulator)
        }
        dependsOn(bootIosTestSimulator)
    }

    // Enable LLVM optimizations for the linuxX64 test binary only. Added for the
    // secp256k1 native benchmark, which moved to libschnorr256k1-bench with the
    // curve code; kept until linuxX64Test is measured without it (an unoptimized
    // binary runs ~20× slower code). Use the binary-level
    // API instead of the -opt freeCompilerArg to avoid the "Unsupported combination
    // of flags: -opt and -g" conflict in Kotlin/Native 2.1+.
    //
    // The Apple test binaries stay unoptimized on purpose. An optimized link is a
    // release-style LTO build with the Kotlin/Native dependency cache disabled: on
    // the 3-core GitHub macOS runner it took 12 minutes for the iOS simulator test
    // binary (2.5 min here), while the unoptimized link takes 45 s here and the
    // test suite minus the benchmark runs in ~90 s instead of ~25 s. Net win on
    // every machine, and it is what made the test-quartz-ios job hit its timeout.
    targets
        .withType<KotlinNativeTarget>()
        .matching { it.konanTarget.family == Family.LINUX }
        .configureEach {
            binaries.withType<TestExecutable>().configureEach {
                optimized = true
                debuggable = false
            }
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

                // What the tests use beside Quartz's own API: the modules keep these to themselves.
                implementation(libs.androidx.compose.runtime.annotation)
                implementation(libs.kotlinx.serialization.cbor)
                implementation(libs.schnorr256k1.kotlin)
            }
        }

        getByName("nonWebTest") {
            dependencies {
                // SQLite bundled driver for the store's tests
                implementation(libs.androidx.sqlite.bundled)
            }
        }

        getByName("jvmAndroidTest") {
            dependencies {
                implementation(libs.okhttp)
                implementation(libs.okhttpCoroutines)
            }
        }

        jvmTest {
            dependencies {
                // Bitcoin secp256k1 bindings
                implementation(libs.secp256k1.kmp.jni.jvm)

                // SQLite bundled driver for JVM tests
                implementation(libs.androidx.sqlite.bundled.jvm)

                // The docs' Ktor client and relay samples (docs/ClientDocSamples.kt and the like)
                implementation(libs.ktor.client.core)
                implementation(libs.ktor.client.cio)
                implementation(libs.ktor.client.websockets)
                implementation(libs.ktor.server.core)
                implementation(libs.ktor.server.netty)
                implementation(libs.ktor.server.websockets)
            }
        }

        getByName("androidHostTest") {
            dependsOn(getByName("nonWebTest"))
            dependencies {
                implementation(libs.kotlin.test)
                implementation(libs.kotlinx.coroutines.test)

                // Bitcoin secp256k1 bindings
                implementation(libs.secp256k1.kmp.jni.jvm)

                // SQLite bundled driver for Host tests
                implementation(libs.androidx.sqlite.bundled.jvm)
            }
        }

        getByName("androidDeviceTest") {
            dependencies {
                // OtsTest builds its own OkHttpClient; the modules keep OkHttp off their api.
                implementation(libs.okhttp)
                implementation(libs.androidx.runner)
                implementation(libs.androidx.core)
                implementation(libs.androidx.junit)
                implementation(libs.androidx.espresso.core)

                implementation(libs.kotlin.test)
                implementation(libs.kotlinx.coroutines.test)

                // Bitcoin secp256k1 bindings to Android
                implementation(libs.secp256k1.kmp.jni.android)
            }
        }
    }
}
