// quartz-community: One-app protocols over Nostr: drss.io, llama.garden, OpenFumes, Routstr,
// Cyberspace, Podcasting 2.0. The convention (build-logic, `quartz.kmp-module`) sets the targets,
// the source-set tree, the compiler, the ABI check and publishing.
plugins {
    id("quartz.kmp-module")
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                api(project(":quartz:nips"))
                api(project(":quartz:cashu"))

                implementation(libs.androidx.compose.runtime.annotation)
            }
        }
    }
}
