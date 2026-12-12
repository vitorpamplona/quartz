// quartz-buzz: The Buzz workspace dialect: channels, stream messages, jobs, huddles and its relay
// policy. The convention (build-logic, `quartz.kmp-module`) sets the targets, the source-set tree,
// the compiler, the ABI check and publishing.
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

                implementation(libs.androidx.compose.runtime.annotation)
            }
        }
    }
}
