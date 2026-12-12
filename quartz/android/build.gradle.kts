// quartz-android: Android-only integrations. NIP-55's external-signer client (intents and the
// content resolver to an installed signer app such as Amber) for now; main code lives in
// androidMain only, so the other targets publish empty klibs. The convention (build-logic,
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
            }
        }

        androidMain {
            dependencies {
                implementation(libs.androidx.core.ktx)
            }
        }
    }
}
