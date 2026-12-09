plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose)
    alias(libs.plugins.vanniktech.maven.publish)
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    // JVM Compose APIs, not the native runtime of the machine publishing this jar.
    api(libs.compose.foundation.desktop)
    api(libs.backdrop.desktop) // Backdrop appears in the public GlassSurface signature.
    implementation(libs.shapes.desktop)
    implementation(libs.kotlinx.coroutines.swing)
    testImplementation(kotlin("test"))
    testRuntimeOnly(compose.desktop.currentOs)
}
