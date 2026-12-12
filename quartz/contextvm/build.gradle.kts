// quartz-contextvm: ContextVM: MCP over Nostr. The convention (build-logic, `quartz.kmp-module`)
// sets the targets, the source-set tree, the compiler, the ABI check and publishing.
plugins {
    id("quartz.kmp-module")
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                api(project(":quartz:nips"))
                api(project(":quartz:client"))

                implementation(libs.androidx.compose.runtime.annotation)
            }
        }
    }
}
