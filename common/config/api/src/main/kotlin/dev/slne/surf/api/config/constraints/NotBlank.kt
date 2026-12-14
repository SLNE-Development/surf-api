package dev.slne.surf.api.config.constraints

import dev.slne.surf.api.config.type.StringOrDefault
import org.spongepowered.configurate.objectmapping.meta.Constraint
import org.spongepowered.configurate.serialize.SerializationException
import java.lang.reflect.Type

/**
 * Requires a string config value to contain at least one non-whitespace character.
 *
 * Applies to `String` and [StringOrDefault]; a [StringOrDefault] that uses the default passes.
 *
 * Usage:
 * ```kotlin
 * @field:NotBlank
 * val name: String = "default"
 * ```
 */
@Target(AnnotationTarget.FIELD)
@Retention(AnnotationRetention.RUNTIME)
annotation class NotBlank

internal object NotBlankFactory : Constraint.Factory<NotBlank, String?> {
    override fun make(data: NotBlank, type: Type): Constraint<String?> {
        return { value ->
            if (value != null && value.isBlank()) {
                throw SerializationException("String must not be blank")
            }
        }
    }
}

internal object NotBlankStringOrDefaultFactory : Constraint.Factory<NotBlank, StringOrDefault?> {
    override fun make(data: NotBlank, type: Type): Constraint<StringOrDefault?> {
        return { stringOrDefault ->
            val value = stringOrDefault?.value

            if (value != null && value.isBlank()) {
                throw SerializationException("String must not be blank")
            }
        }
    }
}
