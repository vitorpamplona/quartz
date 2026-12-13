// quartz-store: Event stores for Nostr: the IEventStore contract, an SQLite store, NIP-50 search
// and NIP-77 sync. The convention (build-logic, `quartz.kmp-module`) sets the targets, the source-
// set tree, the compiler, the ABI check and publishing.
plugins {
    id("quartz.kmp-module")
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                api(project(":quartz:core"))

                // The SQLite KMP driver API: SQLiteConnection is in the store's signatures.
                api(libs.androidx.sqlite)

                // Negentropy set reconciliation (NIP-77)
                api(libs.negentropy.kmp)
            }
        }

        getByName("nonWebMain") {
            dependencies {
                // The SQLite event store's bundled driver. The store runs SQLite's blocking API,
                // which the web driver doesn't offer.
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
