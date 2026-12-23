import com.vanniktech.maven.publish.KotlinMultiplatform
import com.vanniktech.maven.publish.MavenPublishBaseExtension
import com.vanniktech.maven.publish.SourcesJar
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.TestExecutable
import org.jetbrains.kotlin.gradle.tasks.KotlinNativeLink
import org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTest
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest
import org.jetbrains.kotlin.konan.target.Family

// What every Quartz module shares: the targets, the source-set tree, the compiler settings, the
// ABI check and publishing. A module's own build script adds its dependencies and nothing else
// it can avoid; `:quartz`, the umbrella, adds the XCFramework and the tests that need every module.
// Each module's tests are its own (`src/<x>Test/`), wired here the same way for all of them.
//
// The source-set tree (AGENTS.md › Layout): commonMain, with nonWebMain (every target but js and
// wasmJs) above jvmAndroid and nativeMain, and nonJvmMain above nativeMain and linuxAndWebMain,
// which is above linuxMain and webMain (jsMain, wasmJsMain). nativeMain is above appleMain
// (iosMain, macosMain) and linuxMain. Tests mirror it.

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.kotlin.multiplatform.library")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// `quartz.publish=false` in a module's gradle.properties keeps it out of every release:
// quartz/testing, the tests' shared fixtures. It has no API to dump either.
val published = findProperty("quartz.publish")?.toString() != "false"

if (published) {
    pluginManager.apply("com.vanniktech.maven.publish")
    // Releases also go to Nostr + Blossom: publishToNostr. The Magpie settings plugin
    // (settings.gradle.kts) puts it on the build's classpath, so it is applied by id.
    pluginManager.apply("com.vitorpamplona.magpie.publish")
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

fun lib(alias: String) = libs.findLibrary(alias).get()

fun version(alias: String) =
    libs
        .findVersion(alias)
        .get()
        .requiredVersion

// A module's tests are its src/<x>Test/ folders. Android runs the common and nonWeb ones on the host
// (androidHostTest) wherever a module has tests, as the umbrella's suite did, and the device tests
// where a module has src/androidDeviceTest.
val hasTests = file("src").listFiles().orEmpty().any { it.isDirectory && it.name.endsWith("Test") }
val hasDeviceTests = file("src/androidDeviceTest").isDirectory

// iOS-only native test helpers (a loopback SOCKS5 server, Security fixtures): bound to the test
// compilations of the module that has the definition, so none of it ships or becomes API. Only the
// umbrella has one: its Network and Security headers aren't on a Linux host, and a module with
// main code that had it would stop cross-compiling its iOS klibs there.
val appleTestFixtures = file("src/nativeInterop/cinterop/appleTestFixtures.def")

/**
 * `com.vitorpamplona.quartz` for the umbrella, `com.vitorpamplona.quartz.<module>` for the rest, with
 * a hyphen read as a dot (`store-sqlite` is `…quartz.store.sqlite`): a namespace is a Java package.
 */
val androidNamespace =
    if (project.path == ":quartz") "com.vitorpamplona.quartz" else "com.vitorpamplona.quartz.${project.name.replace('-', '.')}"

kotlin {
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    // The public API, dumped to <module>/api/ and committed: `checkKotlinAbi` (part of `check`)
    // fails when the compiled API no longer matches the dump; `updateKotlinAbi` rewrites it. A
    // removed or changed line in the dump's diff is a break for compiled dependents (marmot-kmp,
    // cordn-kmp): see AGENTS.md › Versioning. Linux builds the Apple klibs too, so every host
    // produces the same dump. The umbrella (:quartz) has no main code, so no API and no dump:
    // calling abiValidation is what turns it on, so the umbrella doesn't.
    if (project.path != ":quartz" && published) {
        @OptIn(ExperimentalAbiValidation::class)
        abiValidation {
            // A host that can't build a target keeps that target's part of the committed dump.
            keepLocallyUnsupportedTargets.set(true)
            // Shared between Quartz's own modules, not API: see InternalQuartzApi.
            filters {
                exclude {
                    annotatedWith.add("com.vitorpamplona.quartz.utils.InternalQuartzApi")
                }
            }
        }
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
        namespace = androidNamespace
        compileSdk = version("android-compileSdk").toInt()
        minSdk = version("android-minSdk").toInt()

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
        }

        if (hasTests) withHostTest {}
        if (hasDeviceTests) {
            withDeviceTest {
                instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
            }
        }

        // A module's R8 rules travel with its AAR, so an app that shrinks keeps what the module
        // reads by reflection (its KindModule, which ServiceLoader instantiates).
        if (file("consumer-rules.pro").exists()) {
            optimization {
                consumerKeepRules.apply {
                    publish = true
                    file("consumer-rules.pro")
                }
            }
        }
    }

    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        if (appleTestFixtures.exists()) {
            target.compilations.getByName("test").cinterops.create("appleTestFixtures") {
                definitionFile.set(appleTestFixtures)
            }
        }
    }
    macosArm64()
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

    sourceSets {
        all { languageSettings.optIn("com.vitorpamplona.quartz.utils.InternalQuartzApi") }

        commonMain {
            dependencies {
                implementation(lib("kotlin-stdlib"))
            }
        }

        commonTest {
            dependencies {
                implementation(lib("kotlin-test"))
                implementation(lib("kotlinx-coroutines-test"))
                // The fixtures the modules' tests share (TestResourceLoader, the in-process relay).
                if (project.path != ":quartz:testing") implementation(project(":quartz:testing"))
            }
        }

        // Every target but the web ones: code on libraries with no JS or Wasm build, and on
        // blocking APIs the web has no form of. Must be defined before jvmAndroid and nativeMain.
        val nonWebMain = create("nonWebMain") { dependsOn(commonMain.get()) }
        val nonWebTest = create("nonWebTest") { dependsOn(commonTest.get()) }

        // Native and web: pure-Kotlin actuals both share, where the JVM has its own (java.util,
        // java.math, java.net).
        val nonJvmMain = create("nonJvmMain") { dependsOn(commonMain.get()) }
        val nonJvmTest = create("nonJvmTest") { dependsOn(commonTest.get()) }

        // Linux and the web: the pure-Kotlin actuals for a platform with no library to lean on
        // (no java.net or Foundation): URI parsing, BigDecimal, NFKC.
        val linuxAndWebMain = create("linuxAndWebMain") { dependsOn(nonJvmMain) }

        // js and wasmJs: Kotlin/JS and Kotlin/Wasm on a JavaScript host (a browser or Node).
        val webMain = create("webMain") { dependsOn(linuxAndWebMain) }
        val webTest = create("webTest") { dependsOn(nonJvmTest) }
        listOf("js", "wasmJs").forEach {
            getByName("${it}Main").dependsOn(webMain)
            getByName("${it}Test").dependsOn(webTest)
        }

        // The JVM and Android.
        val jvmAndroid = create("jvmAndroid") { dependsOn(nonWebMain) }
        val jvmAndroidTest = create("jvmAndroidTest") { dependsOn(nonWebTest) }
        jvmMain { dependsOn(jvmAndroid) }
        jvmTest { dependsOn(jvmAndroidTest) }
        androidMain { dependsOn(jvmAndroid) }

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

        val appleMain = create("appleMain") { dependsOn(nativeMain) }
        val appleTest = create("appleTest") { dependsOn(nativeTest) }
        iosMain { dependsOn(appleMain) }
        iosTest { dependsOn(appleTest) }
        listOf("iosArm64", "iosSimulatorArm64").forEach {
            getByName("${it}Main").dependsOn(iosMain.get())
            getByName("${it}Test").dependsOn(iosTest.get())
        }
        val macosMain = create("macosMain") { dependsOn(appleMain) }
        val macosTest = create("macosTest") { dependsOn(appleTest) }
        getByName("macosArm64Main").dependsOn(macosMain)
        getByName("macosArm64Test").dependsOn(macosTest)

        val linuxMain =
            create("linuxMain") {
                dependsOn(nativeMain)
                dependsOn(linuxAndWebMain)
            }
        val linuxTest = create("linuxTest") { dependsOn(nativeTest) }
        getByName("linuxX64Main").dependsOn(linuxMain)
        getByName("linuxX64Test").dependsOn(linuxTest)

        // What every module's tests run on, beside the module's own dependencies.
        nonWebTest.dependencies {
            // The SQLite store's bundled driver
            implementation(lib("androidx-sqlite-bundled"))
        }
        jvmAndroidTest.dependencies {
            implementation(lib("okhttp"))
            implementation(lib("okhttpCoroutines"))
        }
        jvmTest {
            dependencies {
                implementation(lib("secp256k1-kmp-jni-jvm"))
                implementation(lib("androidx-sqlite-bundled-jvm"))
            }
        }
        if (hasTests) {
            getByName("androidHostTest") {
                dependsOn(nonWebTest)
                dependencies {
                    implementation(lib("kotlin-test"))
                    implementation(lib("kotlinx-coroutines-test"))
                    implementation(lib("secp256k1-kmp-jni-jvm"))
                    implementation(lib("androidx-sqlite-bundled-jvm"))
                }
            }
        }
        if (hasDeviceTests) {
            getByName("androidDeviceTest") {
                dependencies {
                    implementation(lib("okhttp"))
                    implementation(lib("androidx-runner"))
                    implementation(lib("androidx-core"))
                    implementation(lib("androidx-junit"))
                    implementation(lib("androidx-espresso-core"))
                    implementation(lib("kotlin-test"))
                    implementation(lib("kotlinx-coroutines-test"))
                    implementation(lib("secp256k1-kmp-jni-android"))
                }
            }
        }
    }

    // An unoptimized Linux test binary runs ~20x slower code, which the vector and benchmark tests
    // feel. The binary-level switch, not -opt, which conflicts with -g. The Apple test binaries stay
    // unoptimized: an optimized link disables the dependency cache and took 12 minutes on the
    // 3-core macOS runner.
    targets
        .withType<KotlinNativeTarget>()
        .matching { it.konanTarget.family == Family.LINUX }
        .configureEach {
            binaries.withType<TestExecutable>().configureEach {
                optimized = true
                debuggable = false
            }
        }
}

// One native test binary links at a time, across every module: an optimized Linux link runs LLVM
// inside the Gradle daemon, outside its heap, and four at once ran a 16 GB machine out of memory.
abstract class NativeTestLinks : BuildService<BuildServiceParameters.None>

val nativeTestLinks =
    gradle.sharedServices.registerIfAbsent("quartzNativeTestLinks", NativeTestLinks::class) {
        maxParallelUsages.set(1)
    }

tasks.withType<KotlinNativeLink>().configureEach {
    if (binary is TestExecutable) usesService(nativeTestLinks)
}

// Test data: the module's own src/commonTest/resources, then quartz/testing/resources, the files
// several modules' tests read (a plain folder, so no jar packs its 72 MB corpus).
// TestResourceLoader (quartz/testing) tries each root in TEST_RESOURCES_ROOT, after the classpath
// on the JVM and Android.
val sharedTestResources = rootProject.file("quartz/testing/resources")
val testResourceRoots = listOf(file("src/commonTest/resources"), sharedTestResources).joinToString(":") { it.path }

tasks.withType<Test>().configureEach {
    maxHeapSize = "4g"
    environment("TEST_RESOURCES_ROOT", testResourceRoots)
    inputs
        .files(fileTree(sharedTestResources))
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("sharedTestResources")
    // Opt-in gate for ProductionReceiverBenchmark (opens sockets to live relays).
    // `-PprodRelayBench=1` reaches the daemon even when an env var would not survive daemon reuse.
    (findProperty("prodRelayBench") as? String)?.let { environment("PROD_RELAY_BENCH", it) }
    // Opt-in gate for StageThroughputBenchmark: `-PstageBench=1` runs every stage, any other value
    // only the stages whose label contains it.
    (findProperty("stageBench") as? String)?.let { systemProperty("stageBench", it) }
    // Opt-in gate for GcPressureBenchmark: `-PgcBench=1`.
    (findProperty("gcBench") as? String)?.let { systemProperty("gcBench", it) }
    // Opt-in gate for BitcoindRegtestTest: a regtest node's RPC URL, `http://user:password@host:port`
    // (tools/bitcoind-regtest/run.sh passes it).
    (findProperty("bitcoindRpc") as? String)?.let { systemProperty("bitcoindRpc", it) }
    // Opt-in gate for KindDispatchBenchmark: `-PkindBench=1`.
    (findProperty("kindBench") as? String)?.let { systemProperty("kindBench", it) }
    // Re-records KindRegistryGoldenTest's file: `-PkindGoldenWrite=<absolute path>`.
    (findProperty("kindGoldenWrite") as? String)?.let { systemProperty("kindGoldenWrite", it) }
    // Benchmark sizes, forwarded to the test JVM.
    listOf(
        "negBenchN",
        "followBenchScale",
        "tagBenchScale",
        "fsBenchScale",
        "powBenchRounds",
        "fanoutBenchSubs",
        "fanoutBenchEvents",
        "fanoutBenchSubsPerConn",
    ).forEach { name -> System.getProperty(name)?.let { systemProperty(name, it) } }
    // Opt-in JFR profiling of a benchmark run (-PnegProfile=/tmp/neg.jfr).
    (findProperty("negProfile") as? String)?.let {
        jvmArgs("-XX:+FlightRecorder", "-XX:StartFlightRecording=filename=$it,settings=profile,dumponexit=true")
    }
}

tasks.withType<KotlinJsTest>().configureEach {
    environment("TEST_RESOURCES_ROOT", testResourceRoots)
}

tasks.withType<KotlinNativeTest>().configureEach {
    environment("TEST_RESOURCES_ROOT", testResourceRoots)
    // The simulator passes a variable on to the test process only with this prefix.
    environment("SIMCTL_CHILD_TEST_RESOURCES_ROOT", testResourceRoots)
}

// A non-standalone test run needs its simulator booted already. CI boots one itself; this boots the
// test task's device (a name or a UDID) everywhere else, so a plain local `iosSimulatorArm64Test`
// works. `simctl boot` fails on a device that is already booted, so only `bootstatus` decides.
val bootIosTestSimulator =
    tasks.register<Exec>("bootIosTestSimulator") {
        group = "verification"
        description = "Boots the simulator iosSimulatorArm64Test runs on, if it is not booted."
        val device = tasks.named<KotlinNativeSimulatorTest>("iosSimulatorArm64Test").flatMap { it.device }
        commandLine("sh", "-c", "xcrun simctl boot \"$1\" 2>/dev/null; xcrun simctl bootstatus \"$1\" -b", "sh")
        argumentProviders.add(CommandLineArgumentProvider { listOf(device.get()) })
    }

tasks.named<KotlinNativeSimulatorTest>("iosSimulatorArm64Test") {
    // Standalone simctl children cannot reach trustd (SecTrustEvaluateWithError fails with
    // OSStatus -26276). Run in the simulator's normal launchd session for the TLS tests.
    standalone.set(false)
    // CI boots one simulator and passes its UDID so the test task cannot select another.
    val testSimulator = providers.gradleProperty("quartz.ios.testSimulator")
    if (testSimulator.isPresent) {
        device.set(testSimulator)
    }
    dependsOn(bootIosTestSimulator)
}

// iOS purity gate: JVM-only APIs in source sets that compile for a non-JVM target. See the script.
apply(from = rootProject.file("gradle/kmp-purity.gradle.kts"))

if (published) extensions.configure<MavenPublishBaseExtension> {
    configure(KotlinMultiplatform(sourcesJar = SourcesJar.Sources()))

    // groupId and version come from the root gradle.properties (GROUP, VERSION_NAME, which CI
    // overrides with ORG_GRADLE_PROJECT_VERSION_NAME); the artifactId from the module's own
    // gradle.properties (POM_ARTIFACT_ID).

    // Releases go to Nostr + Blossom only, through Magpie's publishToNostr: its signed release
    // event pins every file's hash, so the files carry no GPG signatures.

    pom {
        name = providers.gradleProperty("POM_NAME").orElse("Quartz: Nostr Library for Kotlin Multiplatform")
        description = providers.gradleProperty("POM_DESCRIPTION").orElse("Nostr protocol library for Kotlin Multiplatform")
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
