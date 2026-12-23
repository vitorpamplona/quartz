// quartz-store: the event store contract every store implements (IEventStore, the conformance
// suite, ObservableEventStore), the tag indexing the stores share and NIP-77 sync. The stores
// themselves are quartz-store-sqlite and quartz-store-fs. The convention (build-logic,
// `quartz.kmp-module`) sets the targets, the source-set tree, the compiler, the ABI check and
// publishing.
plugins {
    id("quartz.kmp-module")
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                api(project(":quartz:core"))
                // Negentropy set reconciliation (NIP-77)
                api(libs.negentropy.kmp)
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
