package dev.slne.surf.api.config.impl.serializer

import dev.slne.surf.api.config.serializer.ConfigObjectMappers
import dev.slne.surf.api.config.serializer.ConfigSerializerCollections
import dev.slne.surf.api.config.serializer.DefaultConfigSerializerSource
import io.leangen.geantyref.GenericTypeReflector
import org.spongepowered.configurate.objectmapping.ConfigSerializable
import org.spongepowered.configurate.serialize.TypeSerializer
import org.spongepowered.configurate.serialize.TypeSerializerCollection
import org.springframework.beans.factory.ListableBeanFactory
import org.springframework.beans.factory.SmartInitializingSingleton
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory
import org.springframework.beans.factory.getBeansOfType
import org.springframework.stereotype.Component
import java.lang.reflect.Type

/**
 * Builds the serializer collections of config files, ending with the root defaults: the
 * `applyToAll` serializers and the [DefaultConfigSerializerSource]s of surf-api's root context.
 *
 * The root level is read and validated again for every collection, because a default source may
 * depend on the server's phase. It is also validated once when the root context has started, so a
 * duplicate among the annotated defaults fails the start of surf-api's runtime. A duplicate that
 * involves a source's output fails only once a collection is built while the source supplies it,
 * such as the registry serializers that Paper supplies only after its bootstrap phase.
 *
 * @property beanFactory the bean factory of surf-api's root context
 */
@Component
internal class RootConfigSerializers(
    val beanFactory: ConfigurableListableBeanFactory,
) : ConfigSerializerCollections, SmartInitializingSingleton {

    override fun afterSingletonsInstantiated() {
        rootLevel()
    }

    override fun withRootDefaults(serializers: List<TypeSerializer<*>>): TypeSerializerCollection {
        val ownLevel = ConfigSerializerLevel(
            "the serializers passed to ConfigHandles.open",
            serializers.map { serializer -> ConfigSerializerRegistration.of(serializer) },
        )

        return collection(listOf(ownLevel))
    }

    /**
     * Returns a collection that asks [levels] in order, then Configurate's object mapper, then the
     * root defaults and Configurate's own defaults.
     *
     * The object mapper only takes non-enum types annotated with `@ConfigSerializable`. It sits
     * before the root defaults so that such a type keeps the object mapper's file format even when
     * a root default matches its supertype, as Paper's catch-all does for
     * `ConfigurationSerializable`. An annotated enum is left to the root enum serializer, because
     * the object mapper cannot build one.
     */
    fun collection(levels: List<ConfigSerializerLevel>): TypeSerializerCollection {
        val builder = TypeSerializerCollection.defaults().childBuilder()
        for (level in levels) {
            level.registerTo(builder)
        }
        builder.register(
            { type -> isObjectMapped(type) },
            ConfigObjectMappers.createFactory().asTypeSerializer(),
        )
        rootLevel().registerTo(builder)

        return builder.build()
    }

    /**
     * Whether [factory] is the bean factory of surf-api's root context, which is also the context
     * of an application that the root hosts.
     */
    fun isRoot(factory: ListableBeanFactory): Boolean = factory === beanFactory

    private fun isObjectMapped(type: Type): Boolean {
        val rawType = GenericTypeReflector.erase(type)

        return rawType.isAnnotationPresent(ConfigSerializable::class.java) && !rawType.isEnum
    }

    private fun rootLevel(): ConfigSerializerLevel {
        val annotated = SurfConfigSerializerBeans.applyToAll(beanFactory)
        val supplied = beanFactory.getBeansOfType<DefaultConfigSerializerSource>()
            .values
            .flatMap { source -> source.serializers() }
            .map { serializer -> ConfigSerializerRegistration.of(serializer) }

        return ConfigSerializerLevel("surf-api's root context", annotated + supplied)
    }
}
