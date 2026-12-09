import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.UnresolvedDependencyResult

plugins {
    application
    kotlin("jvm") version "2.4.10"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.10"
    id("org.jetbrains.compose") version "1.12.0"
}
kotlin { jvmToolchain(21) }
application { mainClass.set("SmokeKt") }
val smokeVersion = providers.gradleProperty("smokeVersion").get()
val target = providers.gradleProperty("smokeTarget").orNull
val runtimeBundle = dependencies.run {
    target?.let { "org.jetbrains.compose.desktop:desktop-jvm-$it:1.12.0" } ?: compose.desktop.currentOs
}
val platform = runtimeBundle.split(':')[1].removePrefix("desktop-jvm-")

dependencies {
    // No project(), includeBuild(), local jars, or explicit Backdrop dependency.
    implementation("io.github.losewayy:compose-mica:$smokeVersion")
    implementation("io.github.losewayy:compose-mica-glass:$smokeVersion")
    // Runtime only: missing library API dependencies must actually fail compilation.
    runtimeOnly(runtimeBundle)
}

tasks.register("verifyRuntimeGraph") {
    doLast {
        val graph = configurations.runtimeClasspath.get().incoming.resolutionResult
        val unresolved = graph.allDependencies.filterIsInstance<UnresolvedDependencyResult>()
        check(unresolved.isEmpty()) { unresolved.joinToString { it.failure.message.orEmpty() } }
        val modules = graph.allComponents.mapNotNull { it.id as? ModuleComponentIdentifier }
        for (name in listOf("compose-mica", "compose-mica-glass")) {
            check(modules.any { it.group == "io.github.losewayy" && it.module == name && it.version == smokeVersion })
        }
        val desktop = modules.filter { it.group == "org.jetbrains.compose.desktop" && it.module.startsWith("desktop-jvm-") }
            .map { it.module.removePrefix("desktop-jvm-") }.toSet()
        val native = modules.filter { it.group == "org.jetbrains.skiko" && it.module.startsWith("skiko-awt-runtime-") }
            .map { it.module.removePrefix("skiko-awt-runtime-") }.toSet()
        check(desktop == setOf(platform)) { "Expected only $platform; desktop bundles: $desktop" }
        check(native == setOf(platform)) { "Expected only $platform; Skiko runtimes: $native" }
        println("Resolved local Mica + Glass: desktop=$desktop, Skiko=$native")
    }
}
