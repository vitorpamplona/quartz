// quartz-trust: rank people by trust: NIP-85's trust network index and sync, and GrapeRank. The
// kinds they read and publish are quartz-nips'. The convention (build-logic, `quartz.kmp-module`)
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

        commonTest {
            dependencies {
                // Tests only: the tests that store events use the SQLite store.
                implementation(project(":quartz:store-sqlite"))
            }
        }
    }
}
