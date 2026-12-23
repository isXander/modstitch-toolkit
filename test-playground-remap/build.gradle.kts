import net.fabricmc.loom.task.prod.ClientProductionRunTask


plugins {
    java
    `maven-publish`
    id("net.fabricmc.fabric-loom-remap") version "1.19.7" apply false
    id("net.neoforged.gradle.userdev") version "7.1.39" apply false
    id("dev.isxander.mtk.manifests")
    id("dev.isxander.mtk.multiloader")
}

group = "dev.isxander"
version = "1.0.0"

java.toolchain.languageVersion = JavaLanguageVersion.of(21)
tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-parameters")
}

repositories {
    mavenCentral()
    maven("https://maven.isxander.dev/releases")
    maven("https://maven.terraformersmc.com/releases")
    maven("https://maven.quiltmc.org/repository/release")
}

val fabricApiBom = dependencies.platform("net.fabricmc.fabric-api:fabric-api-bom:0.116.19+1.21.1")

dependencies {
    minecraft("com.mojang:minecraft:1.21.1")
    mappings(loom.officialMojangMappings())
    fabricLoader("net.fabricmc:fabric-loader:0.19.2")
    neoforgeImplementation("net.neoforged:neoforge:21.1.268")

    // Fabric mods are in intermediary, so they need the `mod*` configurations.
    modCompileOnly(fabricApiBom)
    modCompileOnly("net.fabricmc.fabric-api:fabric-transitive-access-wideners-v1")
    "modFabricImplementation"(fabricApiBom)
    "modFabricImplementation"("net.fabricmc.fabric-api:fabric-lifecycle-events-v1")
    "modFabricLocalRuntime"(fabricApiBom)
    "modFabricLocalRuntime"("net.fabricmc.fabric-api:fabric-api")

    modCompileOnly("dev.isxander:yet-another-config-lib:3.8.1+1.21.1-fabric") {
        exclude(group = "net.fabricmc.fabric-api")
    }
    "modFabricApi"("dev.isxander:yet-another-config-lib:3.8.1+1.21.1-fabric")
    neoforgeApi("dev.isxander:yet-another-config-lib:3.8.1+1.21.1-neoforge")

    commonImplementation("org.quiltmc.parsers:json:0.3.0")
    commonInclude("org.quiltmc.parsers:json:0.3.0")
    fabricInclude("org.quiltmc.parsers:gson:0.3.0")
    neoforgeInclude("org.jetbrains:annotations:26.0.2")
}

loom.accessWidenerPath = file("src/main/resources/testmod.accesswidener")
minecraft.accessTransformers.file("src/neoforge/resources/META-INF/accesstransformer.cfg")

manifests {
    val common = manifest {
        modId = "testmod"
        version = project.version.toString()
        displayName = "Test Mod"
        licenses.add("LGPL-3.0-or-later")

        mixin("testmod.mixins.json")

        dependency("minecraft", REQUIRED, "[1.21.1]")
        dependency("yet_another_config_lib_v3", REQUIRED, "[3.8,)")
    }
    fabricModJson(sourceSets.fabric.get()) {
        from(common)
        entrypoint("client", "dev.isxander.testmod.fabric.TestFabric")
        accessWidener("testmod.accesswidener")
        mixin("testmod.fabric.mixins.json")
    }
    neoForgeModsToml(sourceSets.neoforge.get()) {
        from(common)
        // Both are required by FML 4 (Minecraft 1.21.1).
        modLoader = "javafml"
        loaderVersion = "[4,)"
        mixin("testmod.neoforge.mixins.json")
    }
}

publishing {
    publications {
        register<MavenPublication>("mavenJava") {
            artifactId = "testmod"
            from(components["java"])
        }
    }
    repositories {
        maven(layout.buildDirectory.dir("repo")) { name = "Build" }
    }
}

// Self-test: `./gradlew runFabricClient -PselfTest` etc. launches the game, logs `[testmod] RESULT`, and exits.
val selfTest = providers.gradleProperty("selfTest").isPresent

loom.runConfigs.configureEach {
    if (selfTest) property("testmod.selfTest", "true")
}
runs.configureEach {
    if (selfTest) systemProperty("testmod.selfTest", "true")
}

// Runs the remapped jar in a production environment, with no dev-time remapping.
dependencies {
    productionRuntimeMods("net.fabricmc.fabric-api:fabric-api:0.116.19+1.21.1")
    productionRuntimeMods("dev.isxander:yet-another-config-lib:3.8.1+1.21.1-fabric")
}
tasks.register<ClientProductionRunTask>("prodFabricClient") {
    // Loom defaults to `remapJar`, which only contains the common code.
    mods.setFrom(tasks.named("remapFabricJar"), configurations.productionRuntimeMods)
    runDir = layout.projectDirectory.dir("runs/prodFabricClient")
    jvmArgs.add("-Dtestmod.selfTest=true")
}
