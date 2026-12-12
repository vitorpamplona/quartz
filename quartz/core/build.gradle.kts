// quartz-core: Nostr events, keys, signing, NIP-19, NIP-44, filters, the relay protocol messages
// and the kinds every client parses. The convention (build-logic, `quartz.kmp-module`) sets the
// targets, the source-set tree, the compiler, the ABI check and publishing.
plugins {
    id("quartz.kmp-module")
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                // In Quartz's own signatures (Flow, crypto-kmp keys, LruCache, JsonElement, persistent
                // collections), so every module and app that calls them compiles against them too.
                api(libs.kotlinx.coroutines.core)
                api(libs.crypto)
                api(libs.androidx.collection)
                api(libs.kotlinx.serialization.json)
                api(libs.kotlinx.collections.immutable)

                // @Immutable and @Stable
                implementation(libs.androidx.compose.runtime.annotation)

                // Pure-Kotlin secp256k1 (libschnorr256k1-kotlin): Secp256k1InstanceKotlin and the
                // backend of the targets secp256k1-kmp doesn't build for.
                implementation(libs.schnorr256k1.kotlin)
            }
        }

        getByName("nonWebMain") {
            dependencies {
                // Bitcoin secp256k1 bindings: libsecp256k1, behind utils/secp256k1/Secp256k1Backend.
                api(libs.secp256k1.kmp.common)
            }
        }

        jvmMain {
            dependencies {
                implementation(libs.secp256k1.kmp.jni.jvm)
            }
        }

        androidMain {
            dependencies {
                api(libs.secp256k1.kmp.jni.android)
            }
        }
    }
}
