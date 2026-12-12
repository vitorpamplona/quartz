// quartz-concord: Concord event kinds, tags and content codecs. The convention (build-logic,
// `quartz.kmp-module`) sets the targets, the source-set tree, the compiler, the ABI check and
// publishing.
plugins {
    id("quartz.kmp-module")
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                api(project(":quartz:nips"))

                implementation(libs.androidx.compose.runtime.annotation)
                implementation(libs.schnorr256k1.kotlin)
            }
        }
    }
}
