// quartz-services: Relay-side services: NIP-43 membership, NIP-86 management, NIP-66 monitoring
// and trust indexes. The convention (build-logic, `quartz.kmp-module`) sets the targets, the
// source-set tree, the compiler, the ABI check and publishing.
plugins {
    id("quartz.kmp-module")
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                api(project(":quartz:nips"))
                api(project(":quartz:client"))
                api(project(":quartz:server"))
            }
        }
    }
}
