// quartz-client: A Nostr relay client: connections, subscriptions, publishing, NIP-42 auth, NIP-77
// sync and OkHttp sockets. The convention (build-logic, `quartz.kmp-module`) sets the targets, the
// source-set tree, the compiler, the ABI check and publishing.
plugins {
    id("quartz.kmp-module")
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                api(project(":quartz:core"))
                api(project(":quartz:store"))

                implementation(libs.androidx.compose.runtime.annotation)
            }
        }

        getByName("jvmAndroid") {
            dependencies {
                // Websockets API
                implementation(libs.okhttp)
                implementation(libs.okhttpCoroutines)
            }
        }

        commonTest {
            dependencies {
                // Tests only: the relay round trips run against the in-process relay and publish NIPs' kinds.
                implementation(project(":quartz:nips"))
                implementation(project(":quartz:relay"))
                // Tests only: the in-process relay and the tests that store events use the SQLite store.
                implementation(project(":quartz:store-sqlite"))
            }
        }
    }
}
