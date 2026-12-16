plugins {
    id("net.fabricmc.fabric-loom")
    kotlin("jvm")
    kotlin("plugin.serialization")
}

version = property("mod_version") as String
group = property("maven_group") as String
base.archivesName = property("archives_base_name") as String

repositories {
    maven("https://repo.hypixel.net/repository/Hypixel/") { name = "Hypixel" }
    maven("https://repo1.maven.org/maven2/") { name = "MavenCentralMirror" }
}

dependencies {
    // Minecraft 26.x ships unobfuscated, so there is no mappings line.
    minecraft("com.mojang:minecraft:${property("minecraft_version")}")
    implementation("net.fabricmc:fabric-loader:${property("loader_version")}")
    implementation("net.fabricmc.fabric-api:fabric-api:${property("fabric_api_version")}")
    implementation("net.fabricmc:fabric-language-kotlin:${property("fabric_kotlin_version")}")
    // Players install the Hypixel Mod API mod themselves; we only compile against its API.
    compileOnly("net.hypixel:mod-api:${property("hypixel_mod_api_version")}")

    testImplementation(platform("org.junit:junit-bom:${property("junit_version")}"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.junit.jupiter:junit-jupiter-params")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

fabricApi {
    // Fabric's client game tests start the real game (headless under Xvfb) and drive it like a player.
    configureTests {
        createSourceSet = true
        modId = "altartracker-gametest"
        enableGameTests = false
        enableClientGameTests = true
        eula = true
    }
}

// After configureTests, which creates the gametest source set.
dependencies {
    // Game tests feed real Mod API location packets through the real API dispatcher.
    "gametestImplementation"("net.hypixel:mod-api:${property("hypixel_mod_api_version")}")
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

kotlin {
    jvmToolchain(25)
    compilerOptions {
        // Keep the language level at 2.4 so the jar runs on Fabric Language Kotlin 1.14.2 and newer.
        languageVersion = org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_4
        apiVersion = org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_4
    }
}

val resourceProps = mapOf(
    "version" to project.version.toString(),
    "minecraft_version" to property("minecraft_version").toString(),
    "loader_version" to property("loader_version").toString(),
    "fabric_kotlin_version" to "1.14.2",
    "hypixel_mod_api_version" to property("hypixel_mod_api_version").toString(),
)

tasks.processResources {
    val props = resourceProps
    inputs.properties(props)
    filesMatching("fabric.mod.json") { expand(props) }
}

tasks.test {
    useJUnitPlatform()
    testLogging { events("passed", "skipped", "failed"); showStandardStreams = false }
}

tasks.jar {
    from("LICENSE") { rename { "${it}_altartracker" } }
}
