// quartz-experimental: Draft and proposed NIPs whose kinds may still change. The convention
// (build-logic, `quartz.kmp-module`) sets the targets, the source-set tree, the compiler, the ABI
// check and publishing.
plugins {
    id("quartz.kmp-module")
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                api(project(":quartz:services"))
                api(project(":quartz:cashu"))
                api(project(":quartz:marmot"))
                api(project(":quartz:concord"))
                api(project(":quartz:buzz"))
                api(project(":quartz:contextvm"))
                api(project(":quartz:openagents"))
                api(project(":quartz:community"))

                implementation(libs.androidx.compose.runtime.annotation)
            }
        }
    }
}
