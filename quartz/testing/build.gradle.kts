// The fixtures more than one module's tests share: TestResourceLoader, the in-process test relay
// (TestRelay, InProcessRelays, RelayClientTest), FakeRelayClient, the SQLite store's BaseDBTest.
// Its main code is test code: every module's tests depend on it (the `quartz.kmp-module`
// convention adds it), and `quartz.publish=false` keeps it out of releases. It depends on the
// modules with no KindModule only, so a module's tests install no other module's kinds through it.
// quartz/plans/2026-12-13-tests-into-modules.md
plugins {
    id("quartz.kmp-module")
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                api(project(":quartz:core"))
                api(project(":quartz:store"))
                api(project(":quartz:client"))
                api(project(":quartz:server"))

                api(libs.kotlin.test)
                api(libs.kotlinx.coroutines.test)
            }
        }

        getByName("jvmAndroid") {
            dependencies {
                // kotlin.test's JVM annotations (BeforeTest, AfterTest) and org.junit for
                // RelayClientTest: a test compilation infers this variant, a main one doesn't.
                api(kotlin("test-junit"))
            }
        }

        getByName("nonWebMain") {
            dependencies {
                // BaseDBTest opens the SQLite store on the bundled driver.
                implementation(libs.androidx.sqlite.bundled)
            }
        }
    }
}
