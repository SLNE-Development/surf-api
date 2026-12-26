@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.server.placeholder

import dev.slne.surf.api.paper.placeholder.Placeholder
import dev.slne.surf.api.paper.placeholder.PlaceholderExpansion
import dev.slne.surf.api.paper.placeholder.PlaceholderExpansionFallback
import dev.slne.surf.api.paper.placeholder.requirePlaceholderName
import org.bukkit.plugin.Plugin
import org.springframework.beans.factory.BeanFactoryUtils
import org.springframework.beans.factory.config.AutowireCapableBeanFactory
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory
import org.springframework.beans.factory.findAnnotationOnBean
import org.springframework.beans.factory.getBeansWithAnnotation
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.util.ClassUtils
import org.springframework.util.ReflectionUtils
import java.util.*

/**
 * Registers the [PlaceholderExpansion] beans of a plugin's context with the
 * [SurfPlaceholderHookImpl].
 *
 * Only the beans defined in the context itself are considered, never those of its ancestors.
 */
internal object PlaceholderExpansionBeans {

    /**
     * Registers the expansion beans of [context], owned by [plugin], and records each definition
     * and each placeholder instance it creates in [registration] as soon as it exists.
     *
     * [registration] therefore holds everything registered or created even when a later
     * registration throws, so that [unregister] and [destroyCreatedInstances] can undo a partial
     * registration.
     *
     * @param context the plugin's full context
     * @param plugin the plugin whose metadata supplies a blank author or version
     * @param hook the hook to register with
     * @param registration receives the registered definitions and created instances
     * @throws IllegalArgumentException if an expansion is malformed or its identifier is taken
     * @throws IllegalStateException if a placeholder plugin rejects an expansion
     * @throws org.springframework.beans.factory.NoUniqueBeanDefinitionException if a class listed
     * in [PlaceholderExpansion.placeholders] matches several beans
     */
    fun register(
        context: ConfigurableApplicationContext,
        plugin: Plugin,
        hook: SurfPlaceholderHookImpl,
        registration: PlaceholderExpansionRegistration,
    ) {
        val beanFactory = context.beanFactory

        for ((name, bean) in context.getBeansWithAnnotation<PlaceholderExpansion>()) {
            val annotation = beanFactory.findAnnotationOnBean<PlaceholderExpansion>(name)
                ?: continue
            val definition = define(
                bean = bean,
                annotation = annotation,
                defaultAuthor = plugin.pluginMeta.authors.joinToString(", "),
                defaultVersion = plugin.pluginMeta.version,
                instanceOf = { type ->
                    placeholderInstance(beanFactory, type, registration.createdInstances)
                },
            )

            hook.register(definition)
            registration.definitions.add(definition)
        }
    }

    /**
     * Unregisters the definitions of [registration] from [hook].
     *
     * @param hook the hook they were registered with
     * @param registration the registration [register] filled
     */
    fun unregister(hook: SurfPlaceholderHookImpl, registration: PlaceholderExpansionRegistration) {
        for (definition in registration.definitions) {
            hook.unregister(definition.identifier, definition.owner)
        }
    }

    /**
     * Destroys the placeholder instances [register] created for [registration].
     *
     * They are no beans of the context, so closing the context does not destroy them.
     *
     * @param beanFactory the bean factory of the context [register] was called with
     * @param registration the registration [register] filled
     */
    fun destroyCreatedInstances(
        beanFactory: AutowireCapableBeanFactory,
        registration: PlaceholderExpansionRegistration,
    ) {
        for (instance in registration.createdInstances) {
            beanFactory.destroyBean(instance)
        }

        registration.createdInstances.clear()
    }

    /**
     * Describes the expansion that [bean] declares with [annotation], with [bean] as its owner.
     *
     * A Kotlin `object` listed in [PlaceholderExpansion.placeholders] contributes its single
     * instance; [instanceOf] supplies the instances of all other listed classes.
     *
     * @param bean the bean annotated with [annotation]
     * @param annotation the bean's [PlaceholderExpansion]
     * @param defaultAuthor the author used when [PlaceholderExpansion.author] is blank
     * @param defaultVersion the version used when [PlaceholderExpansion.version] is blank
     * @param instanceOf returns the instance of a listed class that is no Kotlin `object`
     * @return the definition
     * @throws IllegalArgumentException if the identifier or a placeholder name is malformed, two
     * placeholders share a name, or a [Placeholder] method has an invalid signature
     */
    fun define(
        bean: Any,
        annotation: PlaceholderExpansion,
        defaultAuthor: String,
        defaultVersion: String,
        instanceOf: (Class<*>) -> Any,
    ): ExpansionDefinition {
        val identifier = annotation.identifier
        requirePlaceholderName(identifier, "Expansion identifier")

        val placeholderInstances = annotation.placeholders.map { type ->
            type.objectInstance ?: instanceOf(type.java)
        }
        val fallback = bean as? PlaceholderExpansionFallback

        return ExpansionDefinition(
            identifier = identifier,
            author = annotation.author.ifBlank { defaultAuthor },
            version = annotation.version.ifBlank { defaultVersion },
            declared = collectPlaceholders(listOf(bean) + placeholderInstances),
            fallback = { player, request -> fallback?.onRequest(player, request) },
            owner = bean,
        )
    }

    private fun collectPlaceholders(sources: List<Any>): List<DeclaredPlaceholder> {
        val placeholders = ArrayList<DeclaredPlaceholder>()
        val names = TreeSet(String.CASE_INSENSITIVE_ORDER)

        for (source in sources) {
            val type = ClassUtils.getUserClass(source)

            for (method in ReflectionUtils.getUniqueDeclaredMethods(type)) {
                if (method.isBridge) continue

                val placeholder = method.getAnnotation(Placeholder::class.java) ?: continue

                val name = placeholder.value
                requirePlaceholderName(name, "Placeholder name")
                require(names.add(name)) { "Placeholder '$name' is declared twice" }

                placeholders.add(PlaceholderInvokers.declare(name, source, method))
            }
        }

        return placeholders
    }

    private fun placeholderInstance(
        beanFactory: ConfigurableListableBeanFactory,
        type: Class<*>,
        createdInstances: MutableList<Any>,
    ): Any {
        val beanNames = BeanFactoryUtils.beanNamesForTypeIncludingAncestors(beanFactory, type)
        if (beanNames.isNotEmpty()) return beanFactory.getBean(type)

        val instance = beanFactory.createBean(type)
        createdInstances.add(instance)

        return instance
    }
}

/**
 * The expansions [PlaceholderExpansionBeans.register] registered for one plugin and the
 * placeholder instances it created for them; touched only on the main thread.
 */
internal class PlaceholderExpansionRegistration {

    /**
     * The registered definitions, in registration order.
     */
    val definitions = ArrayList<ExpansionDefinition>()

    /**
     * The placeholder instances created through the context's bean factory instead of taken from
     * its beans.
     */
    val createdInstances = ArrayList<Any>()
}
