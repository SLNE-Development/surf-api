package dev.slne.surf.api.config.serializer

import dev.slne.surf.api.config.constraints.*
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import io.leangen.geantyref.GenericTypeReflector
import org.spongepowered.configurate.ConfigurationNode
import org.spongepowered.configurate.ConfigurationOptions
import org.spongepowered.configurate.kotlin.dataClassFieldDiscoverer
import org.spongepowered.configurate.kotlin.extensions.addConstraint
import org.spongepowered.configurate.objectmapping.ObjectMapper
import org.spongepowered.configurate.objectmapping.meta.Constraint
import org.spongepowered.configurate.serialize.SerializationException
import org.spongepowered.configurate.serialize.TypeSerializer
import java.lang.reflect.Type
import kotlin.reflect.KClass

/**
 * Creates the object mapper factory of config files, with Kotlin data class support and surf-api's
 * constraint annotations.
 *
 * It lives next to the constraint factories, which are internal to this module.
 */
@InternalSurfApi
object ConfigObjectMappers {

    private val constraints: ArrayList<ConstraintRegistration<*, *>> = arrayListOf(
        constraint(PositiveNumberFactory),
        constraint(PositiveNumberIntOrFactory),
        constraint(PositiveNumberDoubleOrFactory),
        constraint(NegativeNumberFactory),
        constraint(NegativeNumberIntOrFactory),
        constraint(NegativeNumberDoubleOrFactory),
        constraint(MinNumberFactory),
        constraint(MinNumberIntOrFactory),
        constraint(MinNumberDoubleOrFactory),
        constraint(MaxNumberFactory),
        constraint(MaxNumberIntOrFactory),
        constraint(MaxNumberDoubleOrFactory),
        constraint(NotBlankFactory),
        constraint(NotBlankStringOrDefaultFactory),
        constraint(TrimmedFactory),
        constraint(TrimmedStringOrDefaultFactory),
        constraint(MaxLengthFactory),
        constraint(MaxLengthStringOrDefaultFactory),
        constraint(MinLengthFactory),
        constraint(MinLengthStringOrDefaultFactory),
        constraint(StartsWithFactory),
        constraint(StartsWithStringOrDefaultFactory),
        constraint(EndsWithFactory),
        constraint(EndsWithStringOrDefaultFactory),
        constraint(ContainsFactory),
        constraint(ContainsStringOrDefaultFactory),
        constraint(RangeFactory),
        constraint(RangeIntOrFactory),
        constraint(RangeDoubleOrFactory),
        constraint(MinSizeFactory),
        constraint(MaxSizeFactory),
        constraint(NotEmptyFactory),
        constraint(NoDuplicatesFactory),
        constraint(MinDurationFactory),
        constraint(MinDurationDurationOrDisabledFactory),
        constraint(MaxDurationFactory),
        constraint(MaxDurationDurationOrDisabledFactory),
        constraint(DisallowValuesFactory),
        constraint(NamespaceFactory),
        constraint(ExistingFileFactory),
        constraint(DirectoryFactory),
        constraint(WritablePathFactory),
    )

    /**
     * Returns a new factory.
     *
     * A factory caches a mapper per type, so each set of files gets its own; a shared one would
     * keep the classes of closed plugins alive.
     *
     * Building the mapper of a class fails with a [SerializationException] when a field carries a
     * constraint annotation that has no factory for the field's type.
     */
    fun createFactory(): ObjectMapper.Factory {
        val builder = ObjectMapper.factoryBuilder().addDiscoverer(dataClassFieldDiscoverer())

        for (registration in constraints) {
            registration.addTo(builder)
        }

        val groups = constraints.groupBy { registration -> registration.annotation }

        for (registrations in groups.values) {
            val valueTypes = registrations.map { registration -> registration.valueType }

            registrations.first().addPlacementCheck(builder, valueTypes)
        }

        return builder.build()
    }

    /**
     * Returns a new serializer of object-mapped classes, backed by [createFactory].
     *
     * Unlike the factory's own serializer, it also reports a mapper build failure while it creates
     * the empty value of a node without content. Configurate swallows that failure there, and a
     * freshly created config file would fail as empty without naming the cause.
     */
    fun createSerializer(): TypeSerializer<Any> {
        return MapperSerializer(createFactory())
    }

    private inline fun <reified A : Annotation, reified T : Any> constraint(
        factory: Constraint.Factory<A, T?>,
    ): ConstraintRegistration<A, T> {
        return ConstraintRegistration(A::class, T::class, factory)
    }
}

private class MapperSerializer(private val factory: ObjectMapper.Factory) : TypeSerializer<Any> {

    private val delegate = factory.asTypeSerializer()

    override fun deserialize(type: Type, node: ConfigurationNode): Any? {
        return delegate.deserialize(type, node)
    }

    override fun serialize(type: Type, obj: Any?, node: ConfigurationNode) {
        delegate.serialize(type, obj, node)
    }

    override fun emptyValue(specificType: Type, options: ConfigurationOptions): Any? {
        factory.get(specificType)

        return delegate.emptyValue(specificType, options)
    }
}

/**
 * Binds the [factory] of [annotation] to the field type [valueType].
 */
private class ConstraintRegistration<A : Annotation, T : Any>(
    val annotation: KClass<A>,
    val valueType: KClass<T>,
    private val factory: Constraint.Factory<A, T?>,
) {

    fun addTo(builder: ObjectMapper.Factory.Builder) {
        builder.addConstraint(annotation, valueType, factory)
    }

    fun addPlacementCheck(builder: ObjectMapper.Factory.Builder, valueTypes: List<KClass<*>>) {
        builder.addConstraint(annotation, ConstraintPlacementCheck(annotation, valueTypes))
    }
}

/**
 * Rejects a field whose type is none of the [valueTypes] its [annotation] has a factory for.
 *
 * Configurate applies only the factories that match a field's type and skips the annotation
 * silently when none does. This factory matches every field, so the mapper build can fail instead.
 */
private class ConstraintPlacementCheck<A : Annotation>(
    private val annotation: KClass<A>,
    private val valueTypes: List<KClass<*>>,
) : Constraint.Factory<A, Any?> {

    override fun make(data: A, type: Type): Constraint<Any?> {
        val boxedType = GenericTypeReflector.box(type)
        val isSupported = valueTypes.any { valueType ->
            GenericTypeReflector.isSuperType(valueType.java, boxedType)
        }

        if (!isSupported) {
            val name = annotation.simpleName
            val supported = valueTypes.joinToString { valueType -> valueType.simpleName.orEmpty() }

            throw SerializationException(
                type,
                "@$name cannot be applied to ${type.typeName}, only to $supported",
            )
        }

        return { }
    }
}
