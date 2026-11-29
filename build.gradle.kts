import groovy.json.JsonSlurper

plugins {
    java
}

group = "testylemonad"

val pluginVersion = JsonSlurper().parse(file("version.json")) as? String
    ?: error("version.json must contain a JSON string")
require(Regex("(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)").matches(pluginVersion)) {
    "version.json must contain a stable version in MAJOR.MINOR.PATCH format"
}
version = pluginVersion

// Each build targets a specific Paper API; do not reuse a JAR for another target.
val paperVersion = providers.gradleProperty("paperVersion").orElse("1.21.1")
val supportedPaperVersions = setOf("1.21.1", "1.21.4", "1.21.5", "1.21.8", "1.21.10", "1.21.11")
require(paperVersion.get() in supportedPaperVersions) {
    "Unsupported Paper version: ${paperVersion.get()}"
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:${paperVersion.get()}-R0.1-SNAPSHOT")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(21)
}

tasks.processResources {
    val properties = mapOf("version" to pluginVersion, "apiVersion" to paperVersion.get())
    inputs.properties(properties)
    filesMatching("plugin.yml") { expand(properties) }
}

tasks.jar {
    archiveBaseName.set("AltarBorder")
    archiveClassifier.set("paper-${paperVersion.get()}")
}
