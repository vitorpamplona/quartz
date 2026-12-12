// quartz-namecoin: the transports NIP-05's Namecoin resolution reads the chain through: ElectrumX
// over TLS (the JVM and Android, iOS through Network.framework) and Namecoin Core's JSON-RPC.
// The resolver itself (`NamecoinNameResolver`, the record parsing, the backends' interfaces)
// stays in quartz-nips, where `Nip05Client` takes it as a hook. The convention (build-logic,
// `quartz.kmp-module`) sets the targets, the source-set tree, the compiler, the ABI check and
// publishing.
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
