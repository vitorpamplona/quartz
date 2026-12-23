// quartz-relay: run a Nostr relay on Quartz's store: sessions, policies, NIP-42, NIP-45, NIP-70,
// NIP-77, NIP-43 membership and NIP-86 management. The convention (build-logic,
// `quartz.kmp-module`) sets the targets, the source-set tree, the compiler, the ABI check and
// publishing.
plugins {
    id("quartz.kmp-module")
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                api(project(":quartz:core"))
                api(project(":quartz:store"))
            }
        }

        commonTest {
            dependencies {
                // Tests only: the relay engine's tests store and serve NIPs' kinds.
                implementation(project(":quartz:nips"))
                // Tests only: the in-process relay and the tests that store events use the SQLite store.
                implementation(project(":quartz:store-sqlite"))
            }
        }
    }
}
