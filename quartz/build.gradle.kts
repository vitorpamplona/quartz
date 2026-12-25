import com.vanniktech.maven.publish.KotlinMultiplatform
import com.vanniktech.maven.publish.SourcesJar
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation
import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework
import org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTest
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.serialization)
    alias(libs.plugins.vanniktech.mavenPublish)
    // Releases also go to Nostr + Blossom: publishToNostr. Its relays come from gradle.properties
    // (magpie.*). No version: the Magpie settings plugin (settings.gradle.kts) already put this
    // plugin on the classpath, and Gradle refuses a second version request for it.
    id("com.vitorpamplona.magpie.publish")
}

kotlin {
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    // The public API, dumped to quartz/api/ and committed: `checkKotlinAbi` (part of `check`)
    // fails when the compiled API no longer matches the dump; `updateKotlinAbi` rewrites it. A
    // removed or changed line in the dump's diff is a break for compiled dependents (marmot-kmp,
    // cordn-kmp): see AGENTS.md › Versioning. Linux builds the Apple klibs too, so every host
    // produces the same dump.
    @OptIn(ExperimentalAbiValidation::class)
    abiValidation {
        // A host that can't build a target keeps that target's part of the committed dump.
        keepLocallyUnsupportedTargets.set(true)
    }
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
            // Built on JDK 25 for users on JDK 21: compile against JDK 21's API too (javac's
            // --release), so a call to an API from a newer JDK fails here, not on their JVM.
            freeCompilerArgs.add("-Xjdk-release=21")
        }
    }

    android {
        namespace = "com.vitorpamplona.quartz"
        compileSdk =
            libs.versions.android.compileSdk
                .get()
                .toInt()
        minSdk =
            libs.versions.android.minSdk
                .get()
                .toInt()

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
        }

        optimization {
            consumerKeepRules.apply {
                publish = true
                file("consumer-rules.pro")
            }
        }

        withHostTest {}

        withDeviceTest {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
    }

    // QuartzKit.xcframework is what Swift Package Manager users get: Package.swift at the repo root
    // points at the zip the release workflow attaches to each GitHub release. Dynamic, so the
    // framework carries every native library it links (secp256k1, SQLite) and a Swift app links
    // nothing else. `assembleQuartzKitReleaseXCFramework` builds it; macOS only.
    val quartzKit = XCFramework("QuartzKit")
    val appleVersion = project.findProperty("VERSION_NAME")?.toString() ?: "0.0.0"

    listOf(iosArm64(), iosSimulatorArm64(), macosArm64()).forEach { target ->
        if (target.name.startsWith("ios")) {
            listOf("networkReceive", "securityTrust", "socks5Framer").forEach { name ->
                target.compilations.getByName("main").cinterops.create(name) {
                    definitionFile.set(project.file("src/nativeInterop/cinterop/$name.def"))
                }
            }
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
            quartzKit.add(this)
        }
    }

    linuxX64()

    // The web targets. Node runs their tests; a browser app consumes the same klibs.
    // Mocha's default timeout is 2 s a test: the suite's vector and benchmark tests take longer.
    js {
        nodejs {
            testTask { useMocha { timeout = "600s" } }
        }
    }

    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        nodejs {
            testTask { useMocha { timeout = "600s" } }
        }
    }

    // This makes sure that the resource file directory is visible for iOS tests.
    val rootDir = "${projectDir.path}/src/commonTest/resources"

    tasks.withType<Test>().configureEach {
        maxHeapSize = "4g"
        // Benchmarks measure, they don't check: FsDriverSelectionBenchmark alone is ~65 s of every
        // run. Opt in with `-Pbenchmarks`, e.g.
        // `./gradlew :quartz:jvmTest -Pbenchmarks --tests "*FsDriverSelectionBenchmark"`.
        // A `--tests` filter that names a benchmark opts in too, so the documented commands still run.
        val benchmarkRequested =
            project.hasProperty("benchmarks") ||
                gradle.startParameter.taskRequests.any { req -> req.args.any { "Bench" in it } }
        if (!benchmarkRequested) {
            filter {
                excludeTestsMatching("*Benchmark")
                excludeTestsMatching("*Bench")
            }
        }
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
        // Opt-in gate for BitcoindRegtestTest: a regtest node's RPC URL,
        // `http://user:password@host:port` (tools/bitcoind-regtest/run.sh passes it).
        (project.findProperty("bitcoindRpc") as? String)?.let { systemProperty("bitcoindRpc", it) }
        // Opt-in gate for StageThroughputBenchmark: `-PstageBench=1` runs every stage, any
        // other value only the stages whose label contains it.
        (project.findProperty("stageBench") as? String)?.let { systemProperty("stageBench", it) }
        // Opt-in gate for DispatchStageBenchmark and FilterMatchBenchmark: `-PrunLoadBenchmark=true`.
        (project.findProperty("runLoadBenchmark") as? String)?.let { systemProperty("runLoadBenchmark", it) }
        // Opt-in gate for GcPressureBenchmark: `-PgcBench=1`.
        (project.findProperty("gcBench") as? String)?.let { systemProperty("gcBench", it) }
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
        .withType<org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget>()
        .matching { it.konanTarget.family == org.jetbrains.kotlin.konan.target.Family.LINUX }
        .configureEach {
            binaries.withType<org.jetbrains.kotlin.gradle.plugin.mpp.TestExecutable>().configureEach {
                optimized = true
                debuggable = false
            }
        }

    // Source set declarations.
    // Declaring a target automatically creates a source set with the same name. By default, the
    // Kotlin Gradle Plugin creates additional source sets that depend on each other, since it is
    // common to share sources between related targets.
    // See: https://kotlinlang.org/docs/multiplatform-hierarchy.html
    sourceSets {
        commonMain {
            dependencies {
                implementation(libs.kotlin.stdlib)
                implementation(libs.kotlinx.coroutines.core)

                // For LruCache
                implementation(libs.androidx.collection)

                // @Immutable and @Stable
                implementation(libs.androidx.compose.runtime.annotation)

                // Kotlin serialization for the times where we need the Json tree and performance is not that important.
                implementation(libs.kotlinx.serialization.json)

                // CBOR serialization for the NUT-00 v4 (cashuB) token wire format.
                implementation(libs.kotlinx.serialization.cbor)

                // immutable collections to avoid recomposition
                implementation(libs.kotlinx.collections.immutable)

                // SQLite KMP driver for event store
                api(libs.androidx.sqlite)

                // Negentropy set reconciliation (NIP-77)
                api(libs.negentropy.kmp)

                // SHA, HMAC, HKDF, AES, ChaCha20, X25519, Ed25519 and secure random, from
                // vitorpamplona/crypto-kmp. api: Quartz's own API takes and returns its types.
                api(libs.crypto)

                // Pure-Kotlin secp256k1 (vitorpamplona/libschnorr256k1-kotlin): Cashu's public-point
                // math and Secp256k1InstanceKotlin. implementation: no Quartz API exposes its types.
                implementation(libs.schnorr256k1.kotlin)
            }
        }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
                implementation(libs.kotlinx.coroutines.test)
            }
        }

        // Every target but the web ones: code on libraries with no JS or Wasm build, and on
        // blocking APIs the web has no form of. Must be defined before jvmAndroid and nativeMain.
        val nonWebMain =
            create("nonWebMain") {
                dependsOn(commonMain.get())

                dependencies {
                    // Bitcoin secp256k1 bindings: libsecp256k1, behind utils/secp256k1/Secp256k1Backend.
                    api(libs.secp256k1.kmp.common)

                    // The SQLite event store's bundled driver. The store runs SQLite's blocking API,
                    // which the web driver doesn't offer.
                    implementation(libs.androidx.sqlite.bundled)
                }
            }

        val nonWebTest =
            create("nonWebTest") {
                dependsOn(commonTest.get())

                dependencies {
                    // SQLite bundled driver for the store's tests
                    implementation(libs.androidx.sqlite.bundled)
                }
            }

        // Native and web: pure-Kotlin actuals both share, where the JVM has its own (java.util,
        // java.math, java.net).
        val nonJvmMain =
            create("nonJvmMain") {
                dependsOn(commonMain.get())
            }

        val nonJvmTest =
            create("nonJvmTest") {
                dependsOn(commonTest.get())
            }

        // Linux and the web: the pure-Kotlin actuals for a platform with no library to lean on
        // (no java.net or Foundation): URI parsing, BigDecimal, NFKC.
        val linuxAndWebMain =
            create("linuxAndWebMain") {
                dependsOn(nonJvmMain)
            }

        // js and wasmJs: Kotlin/JS and Kotlin/Wasm on a JavaScript host (a browser or Node).
        val webMain =
            create("webMain") {
                dependsOn(linuxAndWebMain)
            }

        val webTest =
            create("webTest") {
                dependsOn(nonJvmTest)
            }

        listOf("js", "wasmJs").forEach {
            getByName("${it}Main").dependsOn(webMain)
            getByName("${it}Test").dependsOn(webTest)
        }

        // Must be defined before androidMain and jvmMain
        val jvmAndroid =
            create("jvmAndroid") {
                dependsOn(nonWebMain)

                dependencies {
                    // Websockets API
                    implementation(libs.okhttp)
                    implementation(libs.okhttpCoroutines)
                }
            }

        // Must be defined before androidMain and jvmMain
        val jvmAndroidTest =
            create("jvmAndroidTest") {
                dependsOn(nonWebTest)
                dependencies {
                    implementation(libs.kotlin.test)
                    implementation(libs.kotlinx.coroutines.test)
                }
            }

        jvmMain {
            dependsOn(jvmAndroid)
            dependencies {
                // Bitcoin secp256k1 bindings
                implementation(libs.secp256k1.kmp.jni.jvm)
            }
        }

        jvmTest {
            dependsOn(jvmAndroidTest)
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

        androidMain {
            dependsOn(jvmAndroid)
            dependencies {
                implementation(libs.androidx.core.ktx)

                // Bitcoin secp256k1 bindings to Android
                api(libs.secp256k1.kmp.jni.android)
            }
        }

        getByName("androidHostTest") {
            dependsOn(nonWebTest)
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
                implementation(libs.androidx.runner)
                implementation(libs.androidx.core)
                implementation(libs.androidx.junit)
                implementation(libs.androidx.espresso.core)

                implementation(libs.kotlin.test)
                implementation(libs.kotlinx.coroutines.test)

                // Bitcoin secp256k1 bindings to Android
                api(libs.secp256k1.kmp.jni.android)
            }
        }

        // Must be defined before appleMain, linuxMain, etc.
        val nativeMain =
            create("nativeMain") {
                dependsOn(nonWebMain)
                dependsOn(nonJvmMain)
            }

        val nativeTest =
            create("nativeTest") {
                dependsOn(nonWebTest)
                dependsOn(nonJvmTest)
            }

        // Must be defined before iosMain and macosMain
        val appleMain =
            create("appleMain") {
                dependsOn(nativeMain)
            }

        val appleTest =
            create("appleTest") {
                dependsOn(nativeTest)
            }

        iosMain {
            dependsOn(appleMain)
        }

        getByName("iosArm64Main") {
            dependsOn(iosMain.get())
        }

        getByName("iosSimulatorArm64Main") {
            dependsOn(iosMain.get())
        }

        iosTest {
            dependsOn(appleTest)
        }

        getByName("iosArm64Test") {
            dependsOn(iosTest.get())
        }

        getByName("iosSimulatorArm64Test") {
            dependsOn(iosTest.get())
        }

        val macosMain =
            create("macosMain") {
                dependsOn(appleMain)
            }

        val macosTest =
            create("macosTest") {
                dependsOn(appleTest)
            }

        getByName("macosArm64Main") {
            dependsOn(macosMain)
        }

        getByName("macosArm64Test") {
            dependsOn(macosTest)
        }

        val linuxMain =
            create("linuxMain") {
                dependsOn(nativeMain)
                dependsOn(linuxAndWebMain)
            }

        val linuxTest =
            create("linuxTest") {
                dependsOn(nativeTest)
            }

        getByName("linuxX64Main") {
            dependsOn(linuxMain)
        }

        getByName("linuxX64Test") {
            dependsOn(linuxTest)
        }
    }
}

// iOS purity gate. JVM-only libraries (OkHttp, and Jackson should it come back)
// must never appear
// in source sets that compile for iOS / native / common targets. The KMP
// build would eventually fail with an "unresolved reference" if these
// leaked in, but that requires a macOS runner. This task is a fast Linux
// linter that fails with a clear message before iOS CI ever spins up.
//
// Scope: source sets whose code is compiled for at least one non-JVM
// target. Excludes jvmAndroid, jvmMain, androidMain (and their tests),
// where JVM-only libraries such as OkHttp are legitimately used.
//
// See gradle/kmp-purity.gradle.kts for the pattern table and checked dirs.
apply(from = rootProject.file("gradle/kmp-purity.gradle.kts"))

mavenPublishing {
    // sources publishing is always enabled by the Kotlin Multiplatform plugin
    configure(
        KotlinMultiplatform(
            // whether to publish a sources jar
            sourcesJar = SourcesJar.Sources(),
        ),
    )

    // groupId, artifactId, and version are configured via gradle.properties
    // (GROUP, POM_ARTIFACT_ID, VERSION_NAME) so CI can override VERSION_NAME
    // via ORG_GRADLE_PROJECT_VERSION_NAME without conflicting with a hardcoded value.

    // Releases go to Nostr + Blossom only, through Magpie's publishToNostr (the plugin above): its
    // signed release event pins every file's hash, so the files carry no GPG signatures.

    pom {
        name = "Quartz: Nostr Library for Kotlin Multiplatform"
        description = "Nostr protocol library for Kotlin Multiplatform: JVM, Android, iOS, macOS and Linux"
        inceptionYear = "2025"
        url = "https://github.com/vitorpamplona/quartz/"
        licenses {
            license {
                name = "MIT License"
                url = "https://github.com/vitorpamplona/quartz/blob/main/LICENSE"
            }
        }
        developers {
            developer {
                id = "vitorpamplona"
                name = "Vitor Pamplona"
                url = "https://vitorpamplona.com"
                email = "vitor@vitorpamplona.com"
            }
        }
        scm {
            url = "https://github.com/vitorpamplona/quartz/"
            connection = "scm:git:https://github.com/vitorpamplona/quartz.git"
            developerConnection = "scm:git:ssh://git@github.com/vitorpamplona/quartz.git"
        }
        issueManagement {
            system = "GitHub"
            url = "https://github.com/vitorpamplona/quartz/issues"
        }
    }
}
