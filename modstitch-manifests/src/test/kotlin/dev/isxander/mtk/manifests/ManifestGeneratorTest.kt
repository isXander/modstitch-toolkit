package dev.isxander.mtk.manifests

import dev.isxander.mtk.manifests.gen.FabricModJsonGenerator
import dev.isxander.mtk.manifests.gen.NeoForgeModsTomlGenerator
import dev.isxander.mtk.manifests.spec.FabricModJsonSpec
import dev.isxander.mtk.manifests.spec.NeoForgeModsTomlSpec
import org.gradle.testfixtures.ProjectBuilder
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.dataformat.toml.TomlMapper
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class ManifestGeneratorTest {
    private val jsonMapper = JsonMapper.builder().build()
    private val tomlMapper = TomlMapper()

    @Test
    fun `fabric generator emits common metadata entrypoints mixins contacts and dependency buckets`() {
        val spec = ProjectBuilder.builder().build().objects.newInstance(FabricModJsonSpec::class.java).apply {
            modId.set("example")
            version.set("1.2.3")
            displayName.set("Example Mod")
            description.set("Does useful things")
            licenses.addAll("MIT", "Apache-2.0")
            authors.add("isXander")
            homepage.set("https://example.test")
            sourcesUrl.set("https://example.test/source")
            issueTrackerUrl.set("https://example.test/issues")
            iconPath.set("assets/example/icon.png")
            client()
            entrypoint("main", "example.Main")
            entrypoint("main", "example.OtherMain")
            entrypoint("client", "example.Client", "kotlin")
            mixin("example.mixins.json")
            mixin("example.client.mixins.json", CLIENT)
            accessWidener("example.accesswidener")
            dependency("minecraft", DEPENDS, "[1.20,1.21)")
            dependency("modmenu", SUGGESTS)
            dependency("badmod", BREAKS, "[2.0]")
            contactInformation.put("discord", "https://example.test/discord")
            languageAdapters.put("kotlin", "net.fabricmc.language.kotlin.KotlinAdapter")
            customData.put("extra", "value")
        }

        val expectedText = resourceText("fabric.mod.json")
        val actualText = FabricModJsonGenerator.generate(spec)
        val expected = jsonMapper.readTree(expectedText)
        val actual = jsonMapper.readTree(actualText)

        assertEquals(expected, actual)
        assertEquals(topLevelJsonKeys(expectedText), topLevelJsonKeys(actualText))
    }

    @Test
    fun `neoforge generator emits file mod feature modproperty and dependency sections`() {
        val spec = ProjectBuilder.builder().build().objects.newInstance(NeoForgeModsTomlSpec::class.java).apply {
            modId.set("example")
            namespace.set("example_ns")
            version.set("1.2.3")
            displayName.set("Example Mod")
            description.set("Does useful things")
            licenses.addAll("MIT", "Apache-2.0")
            modLoader.set("javafml")
            loaderVersion.set("[4,)")
            showAsResourcePack.set(true)
            services.add("example.Service")
            fileProperties.put("catalogueImageIcon", "assets/example/icon.png")
            issueTrackerUrl.set("https://example.test/issues")
            homepage.set("https://example.test")
            contributors.addAll("Contributor One", "Contributor Two")
            authors.addAll("Author One", "Author Two")
            licenseUrl.set("https://example.test/license")
            iconFile.set("assets/example/icon.png")
            iconBlur.set(true)
            bannerFile.set("example:textures/gui/banner.png")
            logoFile.set("assets/example/logo.png")
            logoBlur.set(false)
            javaVersion.set("[21,)")
            modProperties.put("catalogueItemIcon", "example:item")
            dependency("minecraft", REQUIRED, "[1.20,1.21)")
            dependency("client_only", OPTIONAL, "[1.0,)", CLIENT)
        }

        val expectedText = resourceText("neoforge.mods.toml")
        val actualText = NeoForgeModsTomlGenerator.generate(spec)
        val expected = tomlMapper.readTree(expectedText)
        val actual = tomlMapper.readTree(actualText)

        assertEquals(expected, actual)
    }

    @Test
    fun `neoforge generator only emits the image properties that were set`() {
        val keys = listOf("iconFile", "bannerFile", "logoFile")
        fun emitted(configure: NeoForgeModsTomlSpec.() -> Unit): List<String> {
            val mod = generateNeoForge(configure).path("mods")[0]
            return keys.filter { mod.has(it) }
        }

        assertEquals(listOf("iconFile"), emitted { iconFile.set("icon.png") })
        assertEquals(listOf("bannerFile"), emitted { bannerFile.set("banner.png") })
        assertEquals(listOf("logoFile"), emitted { logoFile.set("logo.png") })
        assertEquals(listOf("logoFile"), emitted { iconPath.set("logo.png") })
    }

    @Test
    fun `neoforge generator omits new keys when unset`() {
        val manifest = generateNeoForge { mixin("example.mixins.json") }
        val mod = manifest.path("mods")[0]

        assertFalse(manifest.has("licenseURL"))
        listOf("iconFile", "iconBlur", "bannerFile", "logoFile").forEach { assertFalse(mod.has(it), it) }
        assertFalse(manifest.path("mixins")[0].has("behaviorVersion"))
    }

    @Test
    fun `neoforge spec inherits new keys`() {
        val manifest = generateNeoForge {
            val parent = ProjectBuilder.builder().build().objects.newInstance(NeoForgeModsTomlSpec::class.java)
            parent.modId.set("example")
            parent.licenses.add("MIT")
            parent.licenseUrl.set("https://example.test/license")
            parent.iconFile.set("icon.png")
            parent.iconBlur.set(true)
            parent.bannerFile.set("banner.png")
            parent.logoFile.set("logo.png")
            parent.mixin {
                config.set("example.mixins.json")
                behaviorVersion.set("0.17.0")
            }
            from(parent)
        }
        val mod = manifest.path("mods")[0]

        assertEquals("https://example.test/license", manifest.path("licenseURL").asString())
        assertEquals("icon.png", mod.path("iconFile").asString())
        assertEquals(true, mod.path("iconBlur").asBoolean())
        assertEquals("banner.png", mod.path("bannerFile").asString())
        assertEquals("logo.png", mod.path("logoFile").asString())
        assertEquals("0.17.0", manifest.path("mixins")[0].path("behaviorVersion").asString())
    }

    private fun generateNeoForge(configure: NeoForgeModsTomlSpec.() -> Unit): JsonNode {
        val spec = ProjectBuilder.builder().build().objects.newInstance(NeoForgeModsTomlSpec::class.java).apply {
            modId.set("example")
            licenses.add("MIT")
            configure()
        }
        return tomlMapper.readTree(NeoForgeModsTomlGenerator.generate(spec))
    }

    private fun resourceText(name: String): String =
        requireNotNull(javaClass.getResource("/dev/isxander/mtk/manifests/gen/$name")) {
            "Missing test resource $name"
        }.readText()

    private fun topLevelJsonKeys(json: String): List<String> {
        val keys = mutableListOf<String>()
        var depth = 0
        var inString = false
        var escaped = false
        var i = 0

        while (i < json.length) {
            val c = json[i]
            when {
                escaped -> escaped = false
                inString && c == '\\' -> escaped = true
                c == '"' -> {
                    inString = !inString
                    if (inString && depth == 1) {
                        val end = findStringEnd(json, i + 1)
                        var j = end + 1
                        while (j < json.length && json[j].isWhitespace()) j++
                        if (j < json.length && json[j] == ':') {
                            keys += json.substring(i + 1, end)
                        }
                        i = end
                        inString = false
                    }
                }
                !inString && c == '{' -> depth++
                !inString && c == '}' -> depth--
            }
            i++
        }

        return keys
    }

    private fun findStringEnd(json: String, from: Int): Int {
        var escaped = false
        for (i in from until json.length) {
            val c = json[i]
            when {
                escaped -> escaped = false
                c == '\\' -> escaped = true
                c == '"' -> return i
            }
        }
        error("Unterminated string in JSON fixture")
    }

}