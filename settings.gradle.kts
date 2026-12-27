pluginManagement {
    repositories {
        gradlePluginPortal()
        maven("https://maven.neoforged.net/releases")
        maven("https://maven.minecraftforge.net/releases")
        maven("https://maven.fabricmc.net/")
    }
}

plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0" }

rootProject.name = "MonaSpellForge"
include("desktop", "shared", "paper", "fabric", "arcsys-language", "arcsys-compiler", "arcsys-vm", "arcsys-cli")

// Optional selection avoids configuring unrelated loader toolchains for focused client work.
val extraClientLoaders = providers.gradleProperty("extraClientLoaders").orElse("neoforge,forge").get()
    .split(",").map(String::trim).filter(String::isNotEmpty)
require(extraClientLoaders.all { it == "neoforge" || it == "forge" }) { "extraClientLoaders must contain neoforge and/or forge" }
extraClientLoaders.forEach { include(it) }
