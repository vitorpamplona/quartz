plugins {
    `kotlin-dsl`
}

dependencies {
    // The plugins the convention applies, as libraries: their extensions are what it configures.
    implementation(libs.plugins.kotlinMultiplatform.toLibrary())
    implementation(libs.plugins.serialization.toLibrary())
    implementation(libs.plugins.androidKotlinMultiplatformLibrary.toLibrary())
    implementation(libs.plugins.vanniktech.mavenPublish.toLibrary())
}

// A plugin's marker artifact (`<id>:<id>.gradle.plugin`) depends on its implementation, so the
// version catalog's plugin entries serve as libraries without a second list of versions.
fun Provider<PluginDependency>.toLibrary(): Provider<String> = map { "${it.pluginId}:${it.pluginId}.gradle.plugin:${it.version}" }
