// quartz-namecoin: NIP-05 over Namecoin. `NamecoinNip05Resolver`, the `Nip05NameResolver` that
// `Nip05Client` takes for `.bit` names, and what the resolution reads the chain through: the
// ElectrumX protocol and backends, ElectrumX over TLS (the JVM and Android, iOS through
// Network.framework) and Namecoin Core's JSON-RPC. The resolver itself (`NamecoinNameResolver`,
// the record parsing, `IElectrumXClient`) is in quartz-nips until 3.0.0, while `Nip05Client`'s
// deprecated constructor names it. The convention (build-logic, `quartz.kmp-module`) sets the
// targets, the source-set tree, the compiler, the ABI check and publishing.
plugins {
    id("quartz.kmp-module")
}

kotlin {
    // Network.framework, Security and the SOCKS5 framer for the ElectrumX connections on iOS.
    // The iOS cinterops make the Kotlin plugin commonize them; the other native targets'
    // metadata jars read that output without declaring it (Gradle fails them as an implicit
    // dependency once another module compiles native metadata against this one).
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        listOf("networkReceive", "securityTrust", "socks5Framer").forEach { name ->
            target.compilations.getByName("main").cinterops.create(name) {
                definitionFile.set(project.file("src/nativeInterop/cinterop/$name.def"))
            }
        }
    }

    sourceSets {
        commonMain {
            dependencies {
                api(project(":quartz:nips"))

                implementation(libs.androidx.compose.runtime.annotation)
            }
        }

        getByName("jvmAndroid") {
            dependencies {
                // NamecoinCoreRpcClient's JSON-RPC calls.
                implementation(libs.okhttp)
                implementation(libs.okhttpCoroutines)
            }
        }
    }
}

tasks.matching { it.name.endsWith("MetadataElements") }.configureEach {
    dependsOn(tasks.named("commonizeCInterop"))
}
