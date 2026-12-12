// quartz-cashu: Cashu over Nostr: NIP-60 wallets, NIP-61 nutzaps and NIP-87 mint discovery. The
// convention (build-logic, `quartz.kmp-module`) sets the targets, the source-set tree, the
// compiler, the ABI check and publishing.
plugins {
    id("quartz.kmp-module")
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                api(project(":quartz:nips"))
                api(project(":quartz:client"))

                implementation(libs.androidx.compose.runtime.annotation)

                // CBOR serialization for the NUT-00 v4 (cashuB) token wire format.
                implementation(libs.kotlinx.serialization.cbor)

                // Cashu's public-point math (libschnorr256k1-kotlin).
                implementation(libs.schnorr256k1.kotlin)
            }
        }

        getByName("jvmAndroid") {
            dependencies {
                implementation(libs.okhttp)
                implementation(libs.okhttpCoroutines)
            }
        }
    }
}
