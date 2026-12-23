// quartz-store-fs: an event store on the file system, one JSON file per event with hard-linked
// indexes (`FsEventStore`), on the JVM. Main code lives in jvmMain only, so the other targets
// publish empty klibs. The convention (build-logic, `quartz.kmp-module`) sets the targets, the
// source-set tree, the compiler, the ABI check and publishing.
plugins {
    id("quartz.kmp-module")
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                api(project(":quartz:store"))
            }
        }

        commonTest {
            dependencies {
                // Tests only: the store's tests write and query NIPs' kinds, and the parity tests
                // check its answers against the SQLite store's.
                implementation(project(":quartz:nips"))
                implementation(project(":quartz:store-sqlite"))
            }
        }
    }
}
