import com.vanniktech.maven.publish.KotlinMultiplatform
import com.vanniktech.maven.publish.SourcesJar
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

// What every Quartz module shares: the targets, the source-set tree, the compiler settings, the
// ABI check and publishing. A module's own build script adds its dependencies and nothing else
// it can avoid; `:quartz`, the umbrella, adds the tests and the XCFramework.
//
// The source-set tree (AGENTS.md › Layout): commonMain, with nonWebMain (every target but js and
// wasmJs) above jvmAndroid and nativeMain, and nonJvmMain above nativeMain and linuxAndWebMain,
// which is above linuxMain and webMain (jsMain, wasmJsMain). nativeMain is above appleMain
// (iosMain, macosMain) and linuxMain. Tests mirror it.

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.kotlin.multiplatform.library")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.vanniktech.maven.publish")
}

// Releases also go to Nostr + Blossom: publishToNostr. The Magpie settings plugin
// (settings.gradle.kts) puts it on the build's classpath, so it is applied by id.
pluginManager.apply("com.vitorpamplona.magpie.publish")

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

fun lib(alias: String) = libs.findLibrary(alias).get()

fun version(alias: String) =
    libs
        .findVersion(alias)
        .get()
        .requiredVersion

/** `com.vitorpamplona.quartz` for the umbrella, `com.vitorpamplona.quartz.<module>` for the rest. */
val androidNamespace =
    if (project.path == ":quartz") "com.vitorpamplona.quartz" else "com.vitorpamplona.quartz.${project.name}"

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
    if (project.path != ":quartz") {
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

    iosArm64()
    iosSimulatorArm64()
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
    }
}

// iOS purity gate: JVM-only APIs in source sets that compile for a non-JVM target. See the script.
apply(from = rootProject.file("gradle/kmp-purity.gradle.kts"))

mavenPublishing {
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
