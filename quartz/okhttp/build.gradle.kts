// quartz-okhttp: OkHttp implementations of quartz-nips' transport interfaces on the JVM and
// Android: NIP-05's fetcher, NIP-03's calendar and Bitcoin explorer. (NIP-BC's Esplora transport
// is quartz-wallet's, beside the Esplora client it serves.)
// Main code lives in jvmAndroid only, so the other targets publish empty klibs. The convention
// (build-logic, `quartz.kmp-module`) sets the targets, the source-set tree, the compiler, the
// ABI check and publishing.
plugins {
    id("quartz.kmp-module")
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                api(project(":quartz:nips"))
            }
        }

        getByName("jvmAndroid") {
            dependencies {
                api(libs.okhttp)
                implementation(libs.okhttpCoroutines)
            }
        }

        commonTest {
            dependencies {
                // Tests only: the NIP-05 fetcher's test reads through the client's OkHttp guard.
                implementation(project(":quartz:client"))
            }
        }
    }
}
