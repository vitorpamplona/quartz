// quartz-monitor: know which relays answer: NIP-66's prober and monitor, reachability and host
// strikes. NIP-66's kinds are quartz-nips'. The convention (build-logic, `quartz.kmp-module`) sets
// the targets, the source-set tree, the compiler, the ABI check and publishing.
plugins {
    id("quartz.kmp-module")
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                api(project(":quartz:nips"))
                api(project(":quartz:client"))
            }
        }
    }
}
