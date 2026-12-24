package dev.isxander.mtk.manifests.spec

import dev.isxander.mtk.accessx.plugin.ConvertAccessxTask
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskProvider

/**
 * Models a NeoForge `META-INF/neoforge.mods.toml` manifest.
 *
 * Treats the `[[mods]]` array as flat (always one entry in 2026 practice),
 * so most user-facing metadata lives on [ModManifestSpec]. This subclass
 * adds only NMT-specific file-level and `[[mods]]` fields, plus DX overloads
 * using NMT's preferred dependency wording (`required`, `optional`,
 * `discouraged`, `incompatible`).
 */
abstract class NeoForgeModsTomlSpec : ModManifestSpec() {
    /** The language loader. Defaults to `javafml`. */
    @get:Input
    @get:Optional
    abstract val modLoader: Property<String>

    /** Acceptable loader version range (Maven version range format). */
    @get:Input
    @get:Optional
    abstract val loaderVersion: Property<String>

    @get:Input
    @get:Optional
    abstract val showAsResourcePack: Property<Boolean>

    @get:Input
    @get:Optional
    abstract val showAsDataPack: Property<Boolean>

    /**
     * URL of the mod's license, opened when clicking the license text in the mod list screen.
     *
     * Ignored by NeoForge versions without the overhauled mod list screen (added in 26.2.0.50-beta).
     */
    @get:Input
    @get:Optional
    abstract val licenseUrl: Property<String>

    /** Java module services this mod uses. */
    @get:Input
    @get:Optional
    abstract val services: ListProperty<String>

    /** File-level substitution properties. */
    @get:Input
    @get:Optional
    abstract val fileProperties: MapProperty<String, String>

    /** Mod namespace override (defaults to [modId]). */
    @get:Input
    @get:Optional
    abstract val namespace: Property<String>

    /**
     * Square icon shown in the mod list.
     *
     * Accepts a path from the JAR root, `<pack id>#<path>`, or a resource identifier (`namespace:path`).
     *
     * Read by NeoForge 26.2.0.50-beta and later, and 26.1.x versions with the backported mod list screen.
     */
    @get:Input
    @get:Optional
    abstract val iconFile: Property<String>

    /** Whether the icon uses linear (true) or nearest (false) filtering. */
    @get:Input
    @get:Optional
    abstract val iconBlur: Property<Boolean>

    /**
     * Rectangular banner shown in the mod info panel. Accepts the same path formats as [iconFile].
     *
     * Read by the same NeoForge versions as [iconFile].
     */
    @get:Input
    @get:Optional
    abstract val bannerFile: Property<String>

    /**
     * Logo shown in the mod info panel. Alias of [iconPath].
     *
     * NeoForge versions that support [iconFile] and [bannerFile] deprecate this, and show a warning in
     * development if it is present without either of them.
     */
    @get:Internal
    val logoFile: Property<String>
        get() = iconPath

    /** Whether the logo uses linear (true) or nearest (false) filtering. */
    @get:Input
    @get:Optional
    abstract val logoBlur: Property<Boolean>

    /** URL to the mod's update-checker JSON. */
    @get:Input
    @get:Optional
    abstract val updateJSONURL: Property<String>

    /** Download page URL. */
    @get:Input
    @get:Optional
    abstract val modUrl: Property<String>

    /** Path to an enum extension JSON. */
    @get:Input
    @get:Optional
    abstract val enumExtensions: Property<String>

    /** Path to a feature flags JSON. */
    @get:Input
    @get:Optional
    abstract val featureFlags: Property<String>

    /** Acceptable Java version range, written under `[[features.<modId>]]`. */
    @get:Input
    @get:Optional
    abstract val javaVersion: Property<String>

    /**
     * Custom mod properties, written under `[[modproperties.<modId>]]`.
     *
     * Values must be `java.io.Serializable` (primitives, strings, lists, and
     * maps thereof) so the task input can be fingerprinted and survive the
     * Gradle configuration cache. Non-serialisable values will fail the build
     * at task snapshotting time.
     */
    @get:Input
    @get:Optional
    abstract val modProperties: MapProperty<String, Any>

    /** Paths (relative to the JAR root) to access-transformer config files. */
    @get:Input
    @get:Optional
    abstract val accessTransformers: ListProperty<String>

    /**
     * Copies common metadata *and* NMT-specific fields from [other].
     *
     * See [ModManifestSpec.from] for merge semantics; this overload extends
     * it with `modLoader`, `loaderVersion`, `showAsResourcePack`,
     * `showAsDataPack`, `services`, `fileProperties`, `namespace`,
     * `licenseUrl`, `iconFile`, `iconBlur`, `bannerFile`, `logoBlur`,
     * `updateJSONURL`, `modUrl`, `enumExtensions`, `featureFlags`,
     * `javaVersion`, `accessTransformers`, and `modProperties`.
     */
    fun from(other: NeoForgeModsTomlSpec) {
        super.from(other)
        modLoader.set(other.modLoader)
        loaderVersion.set(other.loaderVersion)
        showAsResourcePack.set(other.showAsResourcePack)
        showAsDataPack.set(other.showAsDataPack)
        namespace.set(other.namespace)
        licenseUrl.set(other.licenseUrl)
        iconFile.set(other.iconFile)
        iconBlur.set(other.iconBlur)
        bannerFile.set(other.bannerFile)
        logoBlur.set(other.logoBlur)
        updateJSONURL.set(other.updateJSONURL)
        modUrl.set(other.modUrl)
        enumExtensions.set(other.enumExtensions)
        featureFlags.set(other.featureFlags)
        javaVersion.set(other.javaVersion)

        services.addAll(other.services)
        accessTransformers.addAll(other.accessTransformers)
        fileProperties.putAll(other.fileProperties)
        modProperties.putAll(other.modProperties)
    }

    /** Adds an access-transformer file path. */
    fun accessTransformer(path: String) {
        accessTransformers.add(path)
    }

    /**
     * Adds an access-transformer entry pointing at the output of an
     * `accessx` convert task.
     *
     * The bundled jar path is the output file's name — which matches what
     * `accessx.convert(...)` writes to the resources source dir, so the file
     * sits at the JAR root. Task dependency is preserved via the provider
     * chain.
     */
    fun accessTransformer(task: TaskProvider<ConvertAccessxTask>) {
        accessTransformers.add(task.flatMap { t -> t.outputFile.map { it.asFile.name } })
    }
}
