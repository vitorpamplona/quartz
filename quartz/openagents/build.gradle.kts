// quartz-openagents: OpenAgents NIP-CAP and NIP-EXT. The convention (build-logic, `quartz.kmp-
// module`) sets the targets, the source-set tree, the compiler, the ABI check and publishing.
plugins {
    id("quartz.kmp-module")
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                api(project(":quartz:nips"))

                implementation(libs.androidx.compose.runtime.annotation)
            }
        }
    }
}
