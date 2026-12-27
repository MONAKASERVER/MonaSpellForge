plugins { id("net.fabricmc.fabric-loom") version "1.18.2" }

base { archivesName.set("MonaSpellForge-Fabric-${property("minecraft_version")}") }
java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
    withSourcesJar()
}

dependencies {
    minecraft("com.mojang:minecraft:${property("minecraft_version")}")
    implementation("net.fabricmc:fabric-loader:${property("loader_version")}")
    implementation("net.fabricmc.fabric-api:fabric-api:${property("fabric_api_version")}")
    compileOnly("net.fabricmc:sponge-mixin:0.17.4+mixin.0.8.7")
    implementation(project(":shared"))
    include(project(":shared"))
    implementation("org.java-websocket:Java-WebSocket:1.6.0")
    include("org.java-websocket:Java-WebSocket:1.6.0")
    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    if (project.hasProperty("workspacePreview")) {
        // Fabric Loader 0.19.4's launch libraries (from the official loader profile).
        listOf("asm", "asm-analysis", "asm-commons", "asm-tree", "asm-util").forEach {
            runtimeOnly("org.ow2.asm:$it:9.10.1")
        }
        runtimeOnly("net.fabricmc:sponge-mixin:0.17.4+mixin.0.8.7")
    }
}

tasks.processResources {
    inputs.property("version", project.version)
    filesMatching("fabric.mod.json") { expand("version" to project.version) }
}

loom {
    runs {
        named("client") {
            if (project.hasProperty("workspacePreview")) {
                vmArg("-Dmonaspellforge.preview=true")
                if(project.hasProperty("previewSessions"))vmArg("-Dmonaspellforge.previewSessions=true")
                if(project.hasProperty("previewCompletions"))vmArg("-Dmonaspellforge.previewCompletions=true")
                if (project.hasProperty("magicPreview")) vmArg("-Dmonaspellforge.magicPreview=true")
                if (project.hasProperty("desktopPreview")) vmArg("-Dmonaspellforge.desktopPreview=true")
                if (project.hasProperty("expansionLive")) vmArg("-Dmonaspellforge.expansionLive=true")
                if (project.hasProperty("previewParameters")) vmArg("-Dmonaspellforge.previewParameters=true")
                if (project.hasProperty("previewFixes")) vmArg("-Dmonaspellforge.previewFixes=true")
                vmArg("-Xmx1G")
                programArgs("--width", "1280", "--height", "800")
            }
        }
    }
}

// The desktop UI runs in its own lightweight JVM; Minecraft keeps its headless AWT setting.
val desktopHelper = project(":desktop").layout.buildDirectory.file("libs/MonaSpellForge-Desktop-${project.version}.jar")
tasks.processResources {
    dependsOn(":desktop:shadowJar")
    from(desktopHelper) {
        into("assets/monaspellforge/desktop")
        rename { "desktop-helper.jar" }
    }
}
