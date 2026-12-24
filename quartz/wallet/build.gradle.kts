// quartz-wallet: pay and get paid: NIP-47 Nostr Wallet Connect (the client, the wallet service and
// the connection URI), a Cashu mint client (the mint API, blind signatures, P2PK and NUT-13
// deterministic secrets) for NIP-60 wallets, and NIP-BC's on-chain engines (Bitcoin addresses and
// BIP-21 URIs, the zap builder and its silent-payment variant, the Esplora client and the zap
// verifier). The kinds of all three are quartz-nips'; the PSBT, Taproot and BIP-352 code the
// signers use is quartz-core's. The convention
// (build-logic, `quartz.kmp-module`) sets the targets, the source-set tree, the compiler, the ABI
// check and publishing.
plugins {
    id("quartz.kmp-module")
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                api(project(":quartz:nips"))
                // NIP-06's BIP-32 derivation, for Cashu's deterministic secrets.
                api(project(":quartz:signer"))

                implementation(libs.androidx.compose.runtime.annotation)

                // Cashu's public-point math (libschnorr256k1-kotlin).
                implementation(libs.schnorr256k1.kotlin)
            }
        }

        getByName("jvmAndroid") {
            dependencies {
                // OkHttpMintTransport and OkHttpEsploraTransport, the mint's and Esplora's HTTP
                // transports on the JVM and Android. `api`: their constructors, and the deprecated
                // EsploraBackend's, take an OkHttpClient.
                api(libs.okhttp)
                implementation(libs.okhttpCoroutines)
            }
        }
    }
}
