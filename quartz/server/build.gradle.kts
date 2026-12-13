// quartz-server: A Nostr relay server on Quartz's store: sessions, policies, NIP-42, NIP-45 and
// NIP-77. The convention (build-logic, `quartz.kmp-module`) sets the targets, the source-set tree,
// the compiler, the ABI check and publishing.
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
            }
        }
    }
}
