pluginManagement {
    repositories { gradlePluginPortal(); mavenCentral(); google() }
}
dependencyResolutionManagement {
    repositories {
        exclusiveContent {
            forRepository {
                maven {
                    name = "LocalSmoke"
                    url = uri(providers.gradleProperty("smokeRepo").get())
                    if (providers.gradleProperty("pomOnly").orNull == "true") {
                        metadataSources { mavenPom(); ignoreGradleMetadataRedirection() }
                    }
                }
            }
            filter {
                includeModule("io.github.losewayy", "compose-mica")
                includeModule("io.github.losewayy", "compose-mica-glass")
            }
        }
        mavenCentral()
        google()
    }
}
rootProject.name = "published-consumer"
