package dev.isxander.mtk.multiloader.utils

import org.gradle.testkit.runner.GradleRunner
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains

class ModstitchProblemsFunctionalTest {
    @TempDir
    lateinit var projectDir: File

    @Test
    fun `reports problems as errors`() {
        projectDir.resolve("settings.gradle.kts").writeText("""rootProject.name = "problems-fixture"""")
        projectDir.resolve("build.gradle.kts").writeText(
            """
            plugins {
                id("dev.isxander.mtk.multiloader") apply false
            }

            tasks.register<dev.isxander.mtk.multiloader.jarinjar.PatchFabricModJsonTask>("patchInvalid") {
                resolvedJarsFile.set(layout.projectDirectory.file("resolved-jars.json"))
                inputFabricModJson.set(layout.projectDirectory.file("fabric.mod.json"))
                outputFabricModJson.set(layout.buildDirectory.file("fabric.mod.json"))
            }
            """.trimIndent()
        )
        projectDir.resolve("resolved-jars.json").writeText("""{ "jars": [] }""")
        projectDir.resolve("fabric.mod.json").writeText("[]")

        val result = GradleRunner.create()
            .withProjectDir(projectDir)
            .withArguments("patchInvalid", "--stacktrace")
            .withPluginClasspath()
            .buildAndFail()

        assertContains(result.output, "fabric.mod.json root must be a JSON object.")

        val report = projectDir.resolve("build/reports/problems/problems-report.html").readText()
        assertContains(report, "Modstitch Multiloader")
        assertContains(report, "Could not parse fabric.mod.json")
        assertContains(report, "\"severity\":\"ERROR\"")
    }
}
