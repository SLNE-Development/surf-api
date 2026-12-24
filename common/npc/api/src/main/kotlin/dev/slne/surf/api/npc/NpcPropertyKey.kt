package dev.slne.surf.api.npc

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.serializer
import net.kyori.adventure.key.Key
import kotlin.reflect.KType
import kotlin.reflect.typeOf

/**
 * Names a property of an NPC and the type of its values.
 *
 * Two keys are equal if their [key] is equal, whatever their types, so a plugin declares each key
 * once and shares it. Values must be immutable.
 *
 * @property key the name of the property
 * @property type the type of the values
 * @property serializer serializes the values
 */
class NpcPropertyKey<T : Any>(
    val key: Key,
    val type: KType,
    val serializer: KSerializer<T>,
) {
    override fun equals(other: Any?): Boolean {
        return other === this || other is NpcPropertyKey<*> && other.key == key
    }

    override fun hashCode(): Int = key.hashCode()

    override fun toString(): String = "NpcPropertyKey($key: $type)"
}

/**
 * Creates the property key [key] for values of type [T].
 *
 * @param serializer serializes the values; defaults to the serializer of [T]
 * @throws SerializationException if [serializer] is omitted and [T] has none
 */
@Throws(SerializationException::class)
inline fun <reified T : Any> npcPropertyKey(
    key: Key,
    serializer: KSerializer<T> = serializer(),
): NpcPropertyKey<T> {
    return NpcPropertyKey(key = key, type = typeOf<T>(), serializer = serializer)
}
