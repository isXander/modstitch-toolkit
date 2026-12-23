@file:Suppress("UnstableApiUsage")

package dev.isxander.mtk.multiloader

import dev.isxander.mtk.multiloader.jarinjar.UniversalJarInJar
import dev.isxander.mtk.multiloader.neoverification.VerifyCommonNeoforgeOutput
import dev.isxander.mtk.multiloader.utils.*
import dev.isxander.mtk.multiloader.publishing.configurePublicationCapabilities
import dev.isxander.mtk.multiloader.publishing.setupFeatures
import dev.isxander.mtk.multiloader.remap.setupFabricRemapConfigurations
import dev.isxander.mtk.multiloader.remap.setupFabricRemapJars
import net.fabricmc.loom.task.ManifestModificationAction
import net.fabricmc.loom.task.service.JarManifestService
import net.neoforged.gradle.common.tasks.JarJar
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.file.DuplicatesStrategy
import org.gradle.api.problems.Problems
import org.gradle.api.tasks.SourceSet
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.bundling.Jar
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.scala.ScalaCompile
import org.gradle.kotlin.dsl.*
import org.gradle.language.base.plugins.LifecycleBasePlugin
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import javax.inject.Inject

class MultiloaderPlugin @Inject constructor(
    private val problems: Problems
) : Plugin<Project> {
    override fun apply(target: Project) {
        applyPlugins(target)
        setupFeatures(target)
        configurePublicationCapabilities(target)
        setupCommonConfigurations(target)
        setupFabricClasspath(target)
        setupNeoforgeClasspath(target)
        setupCommonSources(target)
        setupCommonNeoforgeVerification(target)
        if (target.conventionLoomRemap.get()) {
            val sourceSets = target.sourceSets
            setupFabricJarInJar(
                target, setupFabricRemapJars(target, sourceSets.main.get(), sourceSets.fabric.get())
            )
        } else {
            setupFabricJarInJar(target, target.tasks.named<Jar>("fabricJar"))
        }
        setupNeoforgeJarJar(target)
        setupCommonInclude(target)
        if (target.shouldCreateUniversalJar()) {
            setupUniversalJar(target)
        }
        setupJarDepends(target)
        if (!target.conventionLoomRemap.get()) {
            // Loom's remap tasks write the manifest themselves.
            setupLoomManifests(target)
        }
        setupFabricRunConfigs(target)
        setupNeoforgeRunConfigs(target)
        setupClasspathAttributes(target)
    }

    private fun applyPlugins(target: Project) {
        // Used to provide the `api` things.
        target.pluginManager.apply("java-library")

        // Used to provide NeoForge to the `neoforge` source set.
        // Requires the following gradle properties in the target project:
        // This won't actually work until https://github.com/neoforged/NeoGradle/pull/316
        target.extra["neogradle.subsystems.conventions.sourcesets.automatic-inclusion"] = false
        target.extra["neogradle.subsystems.conventions.runs.create-default-run-per-type"] = false
        target.extra["neogradle.subsystems.conventions.configurations.enabled"] = false
        target.extra["neogradle.subsystems.conventions.jarjar.create-main-jarjar=false"] = false

        target.pluginManager.apply("net.neoforged.gradle.userdev")

        // Used to provide Minecraft sources to both `main` and `fabric` source set.
        // Requires the following gradle properties in the target project:
        // - `fabric.loom.disableDefaultRunConfigs=true` (IN A PR, NOT IN LOOM YET)
        if (target.conventionLoomRemap.get()) {
            target.pluginManager.apply("net.fabricmc.fabric-loom-remap")
        } else {
            target.pluginManager.apply("net.fabricmc.fabric-loom")
        }
    }

    private val SourceSetContainer.main get() = named("main")
    private val SourceSetContainer.fabric get() = named("fabric")
    private val SourceSetContainer.neoforge get() = named("neoforge")

    /**
     * Creates the following configurations:
     * - `commonCompileOnly`
     * - `commonRuntimeOnly`
     * - `commonImplementation`
     * - `commonApi`
     * - `commonCompileOnlyApi`
     * - `commonAnnotationProcessor`
     *
     * These configurations are used to share common dependencies between the main, fabric, and neoforge source sets.
     */
    private fun setupCommonConfigurations(target: Project) {
        target.configurations {
            val commonCompileOnly = dependencyScope("commonCompileOnly")
            val commonRuntimeOnly = dependencyScope("commonRuntimeOnly")
            val commonImplementation = dependencyScope("commonImplementation")
            val commonApi = dependencyScope("commonApi")
            val commonCompileOnlyApi = dependencyScope("commonCompileOnlyApi")
            val commonAnnotationProcessor = dependencyScope("commonAnnotationProcessor")

            fun inherit(sourceSet: SourceSet) {
                sourceSet.compileOnlyConfigurationName { extendsFrom(commonCompileOnly) }
                sourceSet.runtimeOnlyConfigurationName { extendsFrom(commonRuntimeOnly) }
                sourceSet.implementationConfigurationName { extendsFrom(commonImplementation) }
                sourceSet.apiConfigurationName { extendsFrom(commonApi) }
                sourceSet.compileOnlyApiConfigurationName { extendsFrom(commonCompileOnlyApi) }
                sourceSet.annotationProcessorConfigurationName { extendsFrom(commonAnnotationProcessor) }
            }

            val sourceSets = target.sourceSets
            inherit(sourceSets.main.get())
            inherit(sourceSets.fabric.get())
            inherit(sourceSets.neoforge.get())
        }
    }

    /**
     * Configures the fabric and neoforge source sets to include common output.
     *
     * - Adds the main source set output to each loader source set's compile classpath
     * - Adds the main source set output to each loader source set's runtime classpath
     * - Bundles main output into loader jars
     */
    private fun setupCommonSources(target: Project) {
        val sourceSets = target.sourceSets

        val main = sourceSets.main.get()
        val fabric = sourceSets.fabric.get()
        val neoforge = sourceSets.neoforge.get()

        fun configureSourceSet(sourceSet: SourceSet) {
            target.dependencies {
                sourceSet.compileOnlyConfigurationName(main.output)
                sourceSet.runtimeOnlyConfigurationName(main.output)
            }

            target.tasks {
                named<Jar>(sourceSet.jarTaskName) {
                    duplicatesStrategy = DuplicatesStrategy.FAIL

                    from(main.output)
                }
                named<Jar>(sourceSet.sourcesJarTaskName) {
                    duplicatesStrategy = DuplicatesStrategy.FAIL

                    from(main.allSource)
                }
            }
        }

        configureSourceSet(fabric)
        configureSourceSet(neoforge)
    }

    /**
     * NeoForge patches vanilla methods and changes their signatures.
     * We need to ensure that the compiled common code is compatible with a NeoForge runtime.
     *
     * To do this, we create an internal source set, `commonNeoforgeCheck`,
     * and run `classes` task. If it succeeds, then the common code is compatible with NeoForge.
     */
    private fun setupCommonNeoforgeVerification(target: Project) {
        val sourceSets = target.sourceSets

        val main = sourceSets.main.get()
        val neoforge = sourceSets.neoforge.get()

        val commonNeoforgeCheck = sourceSets.register("commonNeoforgeCheck") {
            val mainOutput = target.files(main.output)

            resources.setSrcDirs(emptyList<Any>())

            compileClasspath = target.files(
                neoforge.compileClasspath,
            ) - mainOutput

            annotationProcessorPath = target.files(
                neoforge.annotationProcessorPath,
            )

            runtimeClasspath = output + compileClasspath
        }
        // Recompile common sources against NeoForge without assigning their directories
        // to this internal source set. Source roots stay owned by main in IDE models.
        target.tasks.named<JavaCompile>(commonNeoforgeCheck.get().compileJavaTaskName) {
            setSource(main.java)
        }
        target.pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
            val sources = checkNotNull(main.kotlin) {
                "The Kotlin JVM plugin did not register Kotlin sources for main"
            }
            val mainCompile = target.tasks.named<KotlinCompile>(main.getCompileTaskName("kotlin"))
            target.tasks.named<KotlinCompile>(commonNeoforgeCheck.get().getCompileTaskName("kotlin")) {
                setSource(sources)
                // Kotlin embeds the module name in every class's Metadata annotation.
                // The check source set's default name would make identical code differ.
                compilerOptions.moduleName.set(mainCompile.flatMap { it.compilerOptions.moduleName })
            }
        }
        target.pluginManager.withPlugin("scala") {
            val sources = checkNotNull(main.scala) {
                "The Scala plugin did not register Scala sources for main"
            }
            target.tasks.named<ScalaCompile>(commonNeoforgeCheck.get().getCompileTaskName("scala")) {
                setSource(sources)
            }
        }
        val commonNeoforgeCheckClasses = target.tasks.named(commonNeoforgeCheck.get().classesTaskName)

        // Compare bytecode from `commonNeoforgeCheckClasses` (compiled against the NeoForge classpath)
        // against bytecode from `main` (compiled against the common classpath).
        // If they diverge, the common code resolves to different method signatures under NeoForge.
        val verifyCommonNeoforgeOutput = target.tasks.register<VerifyCommonNeoforgeOutput>("verifyCommonNeoforgeOutput") {
            group = "modstitch/multiloader"

            dependsOn(main.classesTaskName, commonNeoforgeCheckClasses)
            mainClasses.from(main.output.classesDirs)
            checkClasses.from(commonNeoforgeCheck.get().output.classesDirs)
        }

        // Any successful NeoForge `classes` build must prove common is NeoForge-compatible.
        target.tasks.named(neoforge.classesTaskName) {
            dependsOn(verifyCommonNeoforgeOutput)
        }
    }

    /**
     * Configures the fabric source set to use the Loom-provided Minecraft classpath.
     *
     * - Extends the fabric source set's compile/runtime classpath with the Minecraft classpath
     * - Sets up `fabricLocalRuntime` configuration
     * - Disables dependency declarations on Loom's `localRuntime` configuration
     * - When remapping, creates the `modFabric*` configurations
     *
     * @see setupCommonSources
     */
    private fun setupFabricClasspath(target: Project) {
        val main = target.sourceSets.main.get()
        val fabric = target.sourceSets.fabric.get()

        target.configurations {
            // The `main` source set *needs* Fabric Loader in order for Loom to resolve its dependencies such as
            // Mixin and ASM. We make a utility configuration for users to use so they don't need to define it twice.
            // TODO: Somehow prevent fabric-loader.jar being on the main compile classpath, and JUST let Loom resolve its dependencies
            val fabricLoader = register("fabricLoader")

            val fabricLocalRuntime = dependencyScope("fabricLocalRuntime")
            named(fabric.runtimeClasspathConfigurationName) { extendsFrom(fabricLocalRuntime) }

            if (target.conventionLoomRemap.get()) {
                setupFabricRemapConfigurations(target, main, fabric)
                // When remapping, Loom only looks for Fabric Loader's dependencies in the `mod*` configurations.
                named("modCompileOnly") { extendsFrom(fabricLoader) }
                named("modFabricImplementation") { extendsFrom(fabricLoader) }
            } else {
                named(main.compileOnlyConfigurationName) { extendsFrom(fabricLoader) }
                named(fabric.implementationConfigurationName) { extendsFrom(fabricLoader) }
            }

            // Keep Loom's provider-backed configuration present for Loom internals,
            // but prevent users from declaring dependencies on the wrong runtime bucket.
            named("localRuntime") {
                isCanBeDeclared = false
                description = "Disabled by modstitch-multiloader; use fabricLocalRuntime or neoforgeLocalRuntime instead."
            }

            // Loom doesn't create the `minecraftNamed*` until afterEvaluate
            // https://github.com/FabricMC/fabric-loom/blob/cf42ac/src/main/java/net/fabricmc/loom/configuration/providers/minecraft/MinecraftSourceSets.java#L123
            target.afterEvaluate {
                val fabric = target.sourceSets.fabric.get()

                // Get *only* the Minecraft-related classpath (includes loader dependencies such as mixin)
                // and give that to fabric. This is instead of mutating the whole classpath in the source set.
                // Common dependencies that need to be shared amongst common and fabric should use the common configurations instead.
                // WARNING: modmuss has said these configurations are Loom internal and subject to breakage/change
                fabric.compileClasspathConfigurationName { extendsFrom(named("minecraftNamedCompile")) }
                fabric.runtimeClasspathConfigurationName { extendsFrom(named("minecraftNamedRuntime")) }
            }
        }

        // name doesn't matter, it's conventionally mod ID but we don't know that
        // gets the main sourceset's resources to appear in dev runs
        target.loom.mods.register("fabric") {
            sourceSet(main)
            sourceSet(fabric)
        }
    }

    /**
     * Registers a `neoforgeLocalRuntime` configuration.
     *
     * - Creates and configures the `neoforgeLocalRuntime` configuration
     */
    private fun setupNeoforgeClasspath(target: Project) {
        target.configurations {
            val neoforge = target.sourceSets.neoforge.get()

            // Create a local runtime configuration scoped for the neoforge source set
            val neoforgeLocalRuntime = dependencyScope("neoforgeLocalRuntime")
            neoforge.runtimeClasspathConfigurationName { extendsFrom(neoforgeLocalRuntime) }
        }
    }

    /**
     * Configures fabric jar-in-jar for the fabric source set.
     *
     * - Prevents use of the default `include` configuration.
     * - Creates a new `fabricInclude` configuration.
     * - Instructs nest jars in `fabricInclude` into [fabricJar], the distributable fabric jar.
     */
    private fun setupFabricJarInJar(target: Project, fabricJar: TaskProvider<out org.gradle.jvm.tasks.Jar>) {
        target.configurations.named("include") {
            dependencies.whenObjectAdded {
                val dependency = this
                throw problems.reporter.throwingLoomIncludeConfigUsage(dependency.name)
            }
        }

        val fabricInclude = target.configurations.dependencyScope("fabricInclude")
        target.loom.nestJars(fabricJar, fabricInclude)
    }

    /**
     * Configures jarJar for the neoforge source set.
     *
     * - Disables the default jarJar feature targeting the main source set.
     * - Enables the jarJar feature targeting the neoforge source set.
     * - Ensures that the jarJar task output does not have the default `-all` classifier.
     */
    private fun setupNeoforgeJarJar(target: Project) {
        // disable the default jarJar feature
        target.jarJar.disable()

        // create the jarJar feature for neoforge
        target.jarJar.forFeature("neoforge")
            .enable() // force-enable jarJar so it produces its jar even when there is nothing to embed

        target.tasks {
            val neoforge = target.sourceSets.neoforge.get()

            // By default, jarJar produces a jar with the classifier suffix `-all`.
            // We instead want the final jar to have no extra classifier, so this swaps around,
            // so the normal jar is the `-slim` and the jarJar is the main classifier.
            named<Jar>(neoforge.jarTaskName) {
                archiveClassifier = "neoforge-slim"
            }
            named<JarJar>("neoforgeJarJar") {
                archiveClassifier = "neoforge"
            }
        }

        target.configurations {
            val neoforgeInclude = dependencyScope("neoforgeInclude")
            named("neoforgeJarJar") { extendsFrom(neoforgeInclude) }
        }
    }

    /**
     * Registers the `commonInclude` configuration, which is included in every loader's jar.
     */
    private fun setupCommonInclude(target: Project) {
        target.configurations {
            val commonInclude = dependencyScope("commonInclude")
            named("fabricInclude") { extendsFrom(commonInclude) }
            named("neoforgeInclude") { extendsFrom(commonInclude) }
        }
    }

    /**
     * A single jar can't contain both intermediary and Mojang names,
     * so there is no universal jar when remapping.
     */
    private fun Project.shouldCreateUniversalJar(): Boolean {
        val remap = conventionLoomRemap.get()
        val universalJar = conventionUniversalJar.getOrElse(!remap)
        if (remap && universalJar) {
            throw GradleException(
                "mtk.multiloader.universalJar is not supported with mtk.multiloader.loomRemap: " +
                    "the Fabric and NeoForge jars use different mappings."
            )
        }
        return universalJar
    }

    /**
     * Configures a jar task to create a universal jar that includes all source sets' classes and universal resources.
     *
     * - Creates a `universalJar` task that includes all source sets' classes.
     * - Creates a `universalSourcesJar` task that includes all source sets' sources.
     * - Adds these tasks to the `assemble` task.
     */
    private fun setupUniversalJar(target: Project) {
        val sourceSets = target.sourceSets

        val universalJar = target.tasks.register<Jar>("universalJar") {
            group = "build"

            archiveClassifier = "universal"
            duplicatesStrategy = DuplicatesStrategy.FAIL

            // only add classes dirs so we can do another resource
            // processing step for Universal JarInJar
            from(sourceSets.main.map { it.output.classesDirs })
            from(sourceSets.fabric.map { it.output.classesDirs })
            from(sourceSets.neoforge.map { it.output.classesDirs })
        }

        val universalJarInJar = target.objects.newInstance<UniversalJarInJar>()
        universalJarInJar.setup(
            target = target,
            universalJar = universalJar,
        )

        target.tasks.register<Jar>("universalSourcesJar") {
            group = "build"

            archiveClassifier = "universal-sources"
            duplicatesStrategy = DuplicatesStrategy.FAIL

            from(sourceSets.main.map { it.allSource })
            from(sourceSets.fabric.map { it.allSource })
            from(sourceSets.neoforge.map { it.allSource })
        }

        target.tasks.named(LifecycleBasePlugin.ASSEMBLE_TASK_NAME) {
            dependsOn("universalJar", "universalSourcesJar")
        }
    }

    private fun setupLoomManifests(target: Project) {
        val manifestServiceProvider = JarManifestService.get(target)

        fun Task.setupManifestService() {
            doLast(ManifestModificationAction(
                manifestServiceProvider,
                "official",
                target.provider { false },
                target.provider { emptyList() }
            ))
            usesService(manifestServiceProvider)
        }

        target.tasks.named<Jar>("fabricJar") {
            setupManifestService()
        }
        if (target.shouldCreateUniversalJar()) {
            target.tasks.named<Jar>("universalJar") {
                setupManifestService()
            }
        }
    }

    /**
     * Configures the `assemble` task to depend on the fabric and neoforge jar tasks.
     * This ensures that the `build` task will produce all jars.
     */
    private fun setupJarDepends(target: Project) {
        val sourceSets = target.sourceSets
        val fabric = sourceSets.fabric.get()
        val neoforge = sourceSets.neoforge.get()

        target.tasks.named(LifecycleBasePlugin.ASSEMBLE_TASK_NAME) {
            dependsOn(fabric.jarTaskName, fabric.sourcesJarTaskName)
            dependsOn(neoforge.jarTaskName, neoforge.sourcesJarTaskName)
        }
    }

    /**
     * Configures everything related to fabric loom run configs:
     * - Removes the default run configs created by Loom that are for the main source set.
     * - Ensures all created run configs use the fabric source set.
     * - Creates some default run configs: `fabricClient` and `fabricServer`.
     */
    private fun setupFabricRunConfigs(target: Project) {
        target.loom.runConfigs {
            // Loom creates a client and server run config by default,
            // these are for the main source set and therefore unwanted.
            if (target.conventionCreateDefaultRuns.get()) {
                remove(getByName("client"))
                remove(getByName("server"))
            }

            // All run configs should be for the fabric source set.
            configureEach {
                sourceSet = target.sourceSets.fabric.name
                runDirectory.convention(target.layout.projectDirectory.dir("runs/$name"))
            }

            if (target.conventionCreateDefaultRuns.get()) {
                // Create some default run configs
                register("fabricClient") {
                    client()
                }
                register("fabricServer") {
                    server()
                }
            }
        }
    }

    /**
     * Configures everything related to neoforge run configs:
     * - Ensures all created run configs use the neoforge source set.
     * - Creates some default run configs: `neoforgeClient` and `neoforgeServer`.
     *
     * This is done with the assumption that the NeoGradle convention:
     * `neogradle.subsystems.conventions.runs.create-default-run-per-type=false`
     * is set, which users will have to configure themselves.
     * Without this convention set, the run config tasks created will conflict with those of the
     * same name created by Loom, which causes a build failure.
     */
    private fun setupNeoforgeRunConfigs(target: Project) {
        target.ngRuns {
            // The convention `neogradle.subsystems.conventions.runs.create-default-run-per-type=false`
            // prevents NeoGradle from making default run configs like Loom

            configureEach {
                val main = target.sourceSets.main.get()
                val neoforge = target.sourceSets.neoforge.get()

                // All run configs should be for the neoforge source set.
                modSources {
                    add(neoforge)
                    add(main)
                    primary = neoforge
                }
                // Makes the IDEA run configs use the correct classpath.
                idea.primarySourceSet = neoforge
            }

            if (target.conventionCreateDefaultRuns.get()) {
                // Create some default run configs
                register("neoforgeClient") {
                    runType("client")
                }
                register("neoforgeServer") {
                    runType("server")
                }
            }
        }
    }

    /**
     * Allows consumption of artifacts with automatic module resolution.
     * If consumers request an artifact and that module has the mcgradleconventions loader attribute,
     * this will allow the artifact to be resolved automatically based on which source set it is requested from.
     *
     * This allows:
     * ```kts
     * dependencies {
     *     // Will resolve the `gizmo-1.0.0.jar` artifact
     *     implementation("org.example:gizmo:1.0.0")
     *     // Will resolve the `gizmo-1.0.0-fabric.jar` artifact
     *     fabricImplementation("org.example:gizmo:1.0.0")
     *     // Will resolve the `gizmo-1.0.0-neoforge.jar` artifact
     *     neoforgeImplementation("org.example:gizmo:1.0.0")
     * }
     * ```
     * Where each will resolve a different variant of the `gizmo` artifact, if it also supports
     * the mcgradleconventions loader attribute. This allows more effective use of Gradle
     * version catalogs.
     */
    private fun setupClasspathAttributes(target: Project) {
        val sourceSets = target.sourceSets

        target.configurations.configureClasspaths(sourceSets.main.get()) {
            attributes {
                attribute(modLoaderAttribute, MOD_LOADER_ATTRIBUTE_COMMON)
            }
        }
        target.configurations.configureClasspaths(sourceSets.fabric.get()) {
            attributes {
                attribute(modLoaderAttribute, MOD_LOADER_ATTRIBUTE_FABRIC)
            }
        }
        target.configurations.configureClasspaths(sourceSets.neoforge.get()) {
            attributes {
                attribute(modLoaderAttribute, MOD_LOADER_ATTRIBUTE_NEOFORGE)
            }
        }
    }
}
