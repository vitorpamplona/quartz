// quartz-nips: the catalogue: the event kinds, tags and helpers of every NIP beyond the core, and
// of the protocols that are only kinds (Marmot, OpenAgents, Cashu's NIP-60/61/87, the one-app
// protocols and the drafts). The
// convention (build-logic, `quartz.kmp-module`) sets the targets, the source-set tree, the
// compiler, the ABI check and publishing.
plugins {
    id("quartz.kmp-module")
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                api(project(":quartz:core"))

                implementation(libs.androidx.compose.runtime.annotation)

                // CBOR serialization for NIP-60's Cashu tokens (the NUT-00 v4 cashuB wire format).
                implementation(libs.kotlinx.serialization.cbor)
            }
        }

        commonTest {
            dependencies {
                // Tests only: NIP-29, NIP-46 and the other relay-backed tests run against the in-process relay.
                implementation(project(":quartz:store"))
                implementation(project(":quartz:client"))
                implementation(project(":quartz:relay"))
                // Tests only: the in-process relay and the tests that store events use the SQLite store.
                implementation(project(":quartz:store-sqlite"))
            }
        }
    }
}
