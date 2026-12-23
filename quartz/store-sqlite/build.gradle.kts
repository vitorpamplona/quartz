// quartz-store-sqlite: Quartz's SQLite event store (`EventStore`, `SQLiteEventStore`) with
// NIP-50 full-text search, on SQLite's bundled driver. Main code lives in nonWebMain: the web
// targets have no driver with SQLite's blocking API, so they publish empty klibs. The convention
// (build-logic, `quartz.kmp-module`) sets the targets, the source-set tree, the compiler, the ABI
// check and publishing.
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

        getByName("nonWebMain") {
            dependencies {
                // The SQLite KMP driver API: SQLiteConnection is in the store's signatures.
                api(libs.androidx.sqlite)
                // The bundled driver, SQLite itself compiled for each target.
                implementation(libs.androidx.sqlite.bundled)
            }
        }

        commonTest {
            dependencies {
                // Tests only: the store's tests write and query NIPs' kinds.
                implementation(project(":quartz:nips"))
            }
        }
    }
}
