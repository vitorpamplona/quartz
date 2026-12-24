// The lean-install check (quartz/plans/2026-12-24-lean-install.md): an Android app that reads six
// kinds, installs only their KindModules and tells R8 the default install is off. CI builds its
// release with R8 and tools/r8-lean/check.py fails when a Quartz package outside the allow-list
// survives. Never published.
//
// -Pr8lean.default builds the same app as a dependent that does nothing: no install call, no
// -assumevalues rule. That is the baseline the plan's measurements compare against.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
}

val defaultInstall = providers.gradleProperty("r8lean.default").isPresent

android {
    namespace = "com.example.r8lean"
    compileSdk =
        libs.versions.android.compileSdk
            .get()
            .toInt()
    defaultConfig {
        applicationId = "com.example.r8lean"
        minSdk =
            libs.versions.android.minSdk
                .get()
                .toInt()
        targetSdk =
            libs.versions.android.compileSdk
                .get()
                .toInt()
        versionCode = 1
        versionName = "1"
        buildConfigField("boolean", "LEAN", (!defaultInstall).toString())
    }
    buildFeatures {
        buildConfig = true
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (!defaultInstall) proguardFiles("lean-rules.pro")
            // Debug-signed: the APK is measured, never shipped.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    packaging {
        resources.excludes += setOf("META-INF/*.kotlin_module", "META-INF/versions/**")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

dependencies {
    implementation(project(":quartz"))
}
