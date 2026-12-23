@file:Suppress("UnstableApiUsage")

package dev.isxander.mtk.multiloader.remap

import dev.isxander.mtk.multiloader.utils.*
import net.fabricmc.loom.api.RemapConfigurationSettings
import net.fabricmc.loom.task.AbstractRemapJarTask
import net.fabricmc.loom.task.RemapJarTask
import net.fabricmc.loom.task.RemapSourcesJarTask
import org.gradle.api.Project
import org.gradle.api.tasks.SourceSet
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.bundling.Jar
import org.gradle.kotlin.dsl.*
import org.gradle.language.base.plugins.LifecycleBasePlugin

/*
 * Support for `net.fabricmc.fabric-loom-remap` (Minecraft <26.1).
 *
 * Everything is compiled in the `named` namespace. Loom only sets up remapping for the `main` source set,
 * so this gives the `fabric` source set the equivalent setup:
 *
 * - `modFabric*` configurations, to consume intermediary mods.
 * - `remapFabricJar` and `remapFabricSourcesJar`, to produce the intermediary jars.
 *
 * NeoForge runs on Mojang's names, so with Mojang mappings the `neoforge` source set needs none of this.
 */

/** Loom's internal configuration containing the mappings jar, required at runtime to remap mixins of mods in dev. */
private const val LOOM_MAPPINGS_FINAL = "mappingsFinal"

/** Marks a jar as needing remapping by consumers' Loom, even if it has no `fabric.mod.json`. */
private const val LOOM_REMAP_MANIFEST_KEY = "Fabric-Loom-Remap"

/**
 * Creates the `modFabric*` configurations, mirroring those which Loom creates for `main`:
 * - `modFabricImplementation`, `modFabricCompileOnly`, `modFabricRuntimeOnly` (by Loom)
 * - `modFabricApi`, `modFabricCompileOnlyApi`, `modFabricLocalRuntime` (Loom only creates these for `main`)
 *
 * The API and runtime dependencies are published with the `fabric` variants.
 */
internal fun setupFabricRemapConfigurations(target: Project, main: SourceSet, fabric: SourceSet) {
    val loom = target.loom

    loom.createRemapConfigurations(fabric)

    fun addRemapConfiguration(name: String, targetConfiguration: String, compile: Boolean, runtime: Boolean) =
        loom.addRemapConfiguration(name) {
            sourceSet.set(fabric)
            targetConfigurationName.set(targetConfiguration)
            onCompileClasspath.set(compile)
            onRuntimeClasspath.set(runtime)
            // Loom's publishing modes can only target main's variants.
            publishingMode.set(RemapConfigurationSettings.PublishingMode.NONE)
        }
    addRemapConfiguration("modFabricApi", fabric.apiConfigurationName, compile = true, runtime = true)
    addRemapConfiguration("modFabricCompileOnlyApi", fabric.compileOnlyApiConfigurationName, compile = true, runtime = false)
    addRemapConfiguration("modFabricLocalRuntime", "fabricLocalRuntime", compile = false, runtime = true)

    target.configurations {
        fabric.apiElementsConfigurationName {
            extendsFrom(named("modFabricApi"), named("modFabricCompileOnlyApi"))
        }
        fabric.runtimeElementsConfigurationName {
            extendsFrom(named("modFabricApi"), named("modFabricImplementation"), named("modFabricRuntimeOnly"))
        }

        named(fabric.runtimeClasspathConfigurationName) { extendsFrom(named(LOOM_MAPPINGS_FINAL)) }

        // Loom resolves copies of these configurations rather than the classpaths,
        // so they need the loader attribute to select the right variant too.
        for (settings in loom.remapConfigurations) {
            val loader = when (settings.sourceSet.get().name) {
                main.name -> MOD_LOADER_ATTRIBUTE_COMMON
                fabric.name -> MOD_LOADER_ATTRIBUTE_FABRIC
                else -> continue
            }
            named(settings.name) {
                // Otherwise they'd be indistinguishable variants of this project.
                isCanBeConsumed = false
                attributes { attribute(modLoaderAttribute, loader) }
            }
        }
    }
}

/**
 * Creates `remapFabricJar` and `remapFabricSourcesJar`, and publishes them in place of the un-remapped jars.
 *
 * Like Loom does for `main`, the un-remapped jars are moved to `build/devlibs`.
 *
 * @return the `remapFabricJar` task
 */
internal fun setupFabricRemapJars(target: Project, main: SourceSet, fabric: SourceSet): TaskProvider<RemapJarTask> {
    val tasks = target.tasks

    fun AbstractRemapJarTask.remapFrom(devJar: TaskProvider<Jar>) {
        group = "fabric"
        inputFile.set(devJar.flatMap { it.archiveFile })
        // Loom defaults to main's classpath, which has neither the fabric dependencies nor fabric's mod mixin targets.
        // Main's classes are bundled in the input.
        classpath.setFrom(fabric.compileClasspath - target.files(main.output))
    }

    fun moveToDevLibs(name: String, devClassifier: String): TaskProvider<Jar> = tasks.named<Jar>(name) {
        archiveClassifier.set(devClassifier)
        destinationDirectory.set(target.layout.buildDirectory.dir("devlibs"))
    }

    val devJar = moveToDevLibs(fabric.jarTaskName, "fabric-dev")
    val devSourcesJar = moveToDevLibs(fabric.sourcesJarTaskName, "fabric-dev-sources")

    val remapJar = tasks.register<RemapJarTask>("remapFabricJar") {
        description = "Remaps the built fabric jar to intermediary mappings."
        archiveClassifier.set("fabric")
        remapFrom(devJar)
    }
    val remapSourcesJar = tasks.register<RemapSourcesJarTask>("remapFabricSourcesJar") {
        description = "Remaps the fabric sources jar to intermediary mappings."
        archiveClassifier.set("fabric-sources")
        remapFrom(devSourcesJar)
    }

    tasks.named(LifecycleBasePlugin.ASSEMBLE_TASK_NAME) {
        dependsOn(remapJar, remapSourcesJar)
    }

    // The common jar isn't a mod, so without this consumers' Loom would leave it in intermediary.
    tasks.named<Jar>(main.jarTaskName) {
        manifest.attributes(LOOM_REMAP_MANIFEST_KEY to "true")
    }

    target.configurations {
        for (name in listOf(fabric.apiElementsConfigurationName, fabric.runtimeElementsConfigurationName)) {
            named(name) {
                outgoing.artifacts.clear()
                outgoing.artifact(remapJar)
                // Classes and resources directories, which are not remapped.
                outgoing.variants.clear()
            }
        }
        named(fabric.sourcesElementsConfigurationName) {
            outgoing.artifacts.clear()
            outgoing.artifact(remapSourcesJar)
        }
    }

    return remapJar
}
