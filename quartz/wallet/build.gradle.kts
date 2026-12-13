// quartz-wallet: pay and get paid: NIP-47 Nostr Wallet Connect (the client, the wallet service and
// the connection URI) and a Cashu mint client (the mint API, blind signatures, P2PK and NUT-13
// deterministic secrets) for NIP-60 wallets. The kinds of both are quartz-nips'. The convention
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
                // OkHttpMintTransport, the mint's HTTP transport on the JVM and Android.
                implementation(libs.okhttp)
                implementation(libs.okhttpCoroutines)
            }
        }
    }
}
