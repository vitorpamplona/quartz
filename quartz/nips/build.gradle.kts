// quartz-nips: The event kinds, tags and helpers of every standard NIP beyond the core. The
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
            }
        }

        commonTest {
            dependencies {
                // Tests only: NIP-29, NIP-46 and the other relay-backed tests run against the in-process server.
                implementation(project(":quartz:store"))
                implementation(project(":quartz:client"))
                implementation(project(":quartz:server"))
            }
        }
    }
}
