package dev.slne.surf.api.config.constraints

import org.spongepowered.configurate.objectmapping.meta.Constraint
import org.spongepowered.configurate.serialize.SerializationException
import java.lang.reflect.Type

/**
 * Prevents specific values from being assigned to the annotated field.
 *
 * This annotation is used to define a set of disallowed string values for a field. If the annotated
 * field's value matches any of the specified disallowed values (case-insensitive), a
 * `SerializationException` is thrown.
 *
 * @property values The array of string values that are disallowed.
 */
@Target(AnnotationTarget.FIELD)
@Retention(AnnotationRetention.RUNTIME)
annotation class DisallowValues(vararg val values: String)

internal object DisallowValuesFactory : Constraint.Factory<DisallowValues, Any?> {
    override fun make(data: DisallowValues, type: Type): Constraint<Any?> {
        return { value ->
            val text = value?.toString()
            val isDisallowed = data.values.any { entry -> entry.equals(text, ignoreCase = true) }

            if (isDisallowed) {
                throw SerializationException("Value '$value' is not allowed")
            }
        }
    }
}
