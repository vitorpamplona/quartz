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

        getByName("jvmAndroid") {
            dependencies {
                // The OkHttp transports of NIP-05, NIP-03 timestamps and Esplora.
                implementation(libs.okhttp)
                implementation(libs.okhttpCoroutines)
            }
        }

        androidMain {
            dependencies {
                implementation(libs.androidx.core.ktx)
            }
        }
    }
}
