import org.gradle.api.attributes.plugin.GradlePluginApiVersion
import org.gradle.plugin.compatibility.compatibility

plugins {
    id("modstitch.gradle-plugin-conventions")
}

version = "0.1.11"

dependencies {
    compileOnly(libs.plugins.fabric.loom.asDependency())
    compileOnly(libs.plugins.neogradle.asDependency())
    compileOnly(libs.plugins.kotlin.jvm.asDependency())

    implementation(libs.jackson.databind)
}

// Older Gradle versions fail to resolve the plugin with a message stating the required version.
configurations.runtimeElements {
    attributes {
        attribute(GradlePluginApiVersion.GRADLE_PLUGIN_API_VERSION_ATTRIBUTE, objects.named("9.9.0"))
    }
}

gradlePlugin {
    plugins {
        register("multiloader") {
            id = "dev.isxander.mtk.multiloader"
            implementationClass = "dev.isxander.mtk.multiloader.MultiloaderPlugin"
            displayName = "MTK: Multiloader"
            description = "Provides conventions for creating multiloader projects."
            tags = listOf("modstitch-toolkit", "minecraft")
            compatibility {
                features {
                    configurationCache = true
                }
            }
        }
    }
}
