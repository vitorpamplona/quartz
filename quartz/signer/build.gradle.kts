// quartz-signer: sign with keys the app doesn't hold, or be the signer: NIP-46's remote signer and
// bunker, NIP-55's Android external signer (androidMain only: the one androidx dependency), NIP-5F's
// socket signer, NIP-49's encrypted keys and NIP-06's seed words. NIP-46's messages, kind 24133
// and URIs stay in quartz-core, where Kite reads and writes them; their results and kotlinx codecs
// (registered by SignerKindModule) are here. The convention (build-logic, `quartz.kmp-module`)
// sets the targets, the source-set tree, the compiler, the ABI check and publishing.
plugins {
    id("quartz.kmp-module")
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                api(project(":quartz:core"))
                // NIP-46 talks to the remote signer through relays.
                api(project(":quartz:client"))

                implementation(libs.androidx.compose.runtime.annotation)
            }
        }

        androidMain {
            dependencies {
                implementation(libs.androidx.core.ktx)
            }
        }

        commonTest {
            dependencies {
                // Tests only: the bunker round trips run against the in-process relay and sign NIPs' kinds.
                implementation(project(":quartz:nips"))
                implementation(project(":quartz:relay"))
                // Tests only: the in-process relay and the tests that store events use the SQLite store.
                implementation(project(":quartz:store-sqlite"))
            }
        }
    }
}
