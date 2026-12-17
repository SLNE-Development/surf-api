package dev.slne.surf.api.gradle.generators.pluginfiles

import dev.slne.surf.api.gradle.platform.invalidPluginFile
import org.gradle.api.NamedDomainObjectContainer
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Nested
import org.gradle.kotlin.dsl.domainObjectContainer
import org.intellij.lang.annotations.Pattern
import org.intellij.lang.annotations.RegExp
import javax.inject.Inject

@RegExp
private const val ID_REGEX = "[a-z][a-z0-9-_]{0,63}"
private val idRegex = ID_REGEX.toRegex()

public abstract class MinestomPluginFile @Inject constructor(
    objects: ObjectFactory,
) : CommonPluginFile(objects) {
    @get:Pattern(ID_REGEX)
    @get:Input
    public abstract val id: Property<String>

    @get:Input
    public abstract val main: Property<String>

    @get:Input
    public abstract val name: Property<String>

    @get:Input
    public abstract val version: Property<String>

    @get:Input
    public abstract val description: Property<String>

    @get:Input
    public abstract val url: Property<String>

    @get:Input
    public abstract val authors: ListProperty<String>

    @get:Nested
    public val pluginDependencies: NamedDomainObjectContainer<Dependency> = objects
        .domainObjectContainer(Dependency::class)

    public abstract class Dependency @Inject constructor(
        @get:Input public val name: String,
    ) {
        @get:Input
        public abstract val optional: Property<Boolean>

        @get:Input
        internal abstract val enabled: Property<Boolean>

        init {
            optional.convention(false)
            enabled.convention(true)
        }
    }

    override fun configuredMain(): Provider<String> = main

    override fun validate() {
        val id = id.orNull ?: invalidPluginFile("Plugin id not set")

        if (!(idRegex.matches(id))) {
            invalidPluginFile("Invalid plugin id! Should match $idRegex")
        }

        if (version.orNull.isNullOrBlank()) {
            invalidPluginFile("Plugin version not set")
        }

        if (effectiveMain().orNull.isNullOrBlank()) {
            invalidPluginFile("Main class not set")
        }

        for (dependency in pluginDependencies) {
            if (dependency.name.isBlank()) {
                invalidPluginFile("Dependency id not set")
            }
        }
    }
}