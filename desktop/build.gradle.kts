// The helper is embedded as a standalone JAR; application distributions are not used.
plugins {
    java
    id("com.gradleup.shadow") version "8.3.6"
}
java { toolchain.languageVersion.set(JavaLanguageVersion.of(25)) }
dependencies {
    implementation(project(":shared"))
    implementation("com.google.code.gson:gson:2.13.2")
    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
tasks.shadowJar {
    archiveBaseName.set("MonaSpellForge-Desktop")
    archiveClassifier.set("")
    manifest { attributes["Main-Class"] = "net.monacraft.spellforge.desktop.DesktopMain" }
    mergeServiceFiles()
}
tasks.test {
    dependsOn(tasks.shadowJar)
    systemProperty("monaspellforge.desktop.jar", tasks.shadowJar.get().archiveFile.get().asFile.absolutePath)
    if(project.hasProperty("desktopUiTest")) {
        systemProperty("monaspellforge.desktop.testUI", "true")
        systemProperty("java.awt.headless", "false")
    }
}
