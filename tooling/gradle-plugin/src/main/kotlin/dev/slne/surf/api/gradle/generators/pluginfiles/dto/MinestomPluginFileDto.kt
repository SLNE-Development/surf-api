package dev.slne.surf.api.gradle.generators.pluginfiles.dto

import dev.slne.surf.api.gradle.generators.pluginfiles.MinestomPluginFile
import kotlinx.serialization.Serializable

@Serializable
internal data class MinestomPluginFileDto(
    val id: String? = null,
    val main: String? = null,
    val name: String? = null,
    val version: String? = null,
    val description: String? = null,
    val url: String? = null,
    val authors: List<String>? = null,
    val dependencies: List<DependencyDto>? = null,
) {
    @Serializable
    data class DependencyDto(
        val id: String,
        val optional: Boolean,
    )

    companion object {
        fun fromFile(file: MinestomPluginFile): MinestomPluginFileDto {
            return MinestomPluginFileDto(
                id = file.id.orNull,
                main = file.effectiveMain().orNull,
                name = file.name.orNull,
                version = file.version.orNull,
                description = file.description.orNull,
                url = file.url.orNull,
                authors = file.authors.orNull,
                dependencies = file.pluginDependencies
                    .filter { it.enabled.get() }
                    .map { DependencyDto(it.name, it.optional.get()) },
            )
        }
    }
}


