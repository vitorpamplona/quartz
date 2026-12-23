// quartz-git: NIP-34's git engine: objects, packfiles and deltas, smart HTTP fetch and push, the
// merge planner, and GRASP pushes. NIP-34's event classes stay in quartz-nips. The convention
// (build-logic, `quartz.kmp-module`) sets the targets, the source-set tree, the compiler, the ABI
// check and publishing.
plugins {
    id("quartz.kmp-module")
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                api(project(":quartz:nips"))
                // GraspPusher publishes the signed repository state before it pushes.
                api(project(":quartz:client"))

                implementation(libs.androidx.compose.runtime.annotation)
            }
        }

        getByName("jvmAndroid") {
            dependencies {
                // OkHttpGitTransport, the smart HTTP transport on the JVM and Android.
                implementation(libs.okhttp)
                implementation(libs.okhttpCoroutines)
            }
        }

        commonTest {
            dependencies {
                // Tests only: the GRASP push tests run against the in-process relay.
                implementation(project(":quartz:relay"))
                // Tests only: the in-process relay and the tests that store events use the SQLite store.
                implementation(project(":quartz:store-sqlite"))
            }
        }
    }
}
