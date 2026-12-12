package dev.slne.surf.api.paper.server.config.serializers

import dev.slne.surf.api.config.serializer.SurfConfigSerializer
import io.leangen.geantyref.GenericTypeReflector
import org.bukkit.configuration.serialization.ConfigurationSerializable
import org.bukkit.configuration.serialization.ConfigurationSerialization
import org.spongepowered.configurate.ConfigurationNode
import org.spongepowered.configurate.serialize.SerializationException
import org.spongepowered.configurate.serialize.TypeSerializer
import java.lang.reflect.Type

/**
 * Reads and writes any [ConfigurationSerializable] through its Bukkit map form.
 *
 * A nested [ConfigurationSerializable] is written with Bukkit's `==` type alias and read back as an
 * object, as Bukkit's own YAML configuration does. A nested value whose class is not registered
 * with Bukkit is written as a plain map, because its alias could not be read back. Writing
 * replaces the node's previous content, so keys the value no longer writes do not survive.
 *
 * Keys of a nested plain map keep their type. Only the keys of the value itself and of a nested
 * [ConfigurationSerializable] become strings, as Bukkit's `deserialize` takes a `Map<String, *>`.
 */
@SurfConfigSerializer
internal class BukkitConfigurationSerializableSerializer :
    TypeSerializer<ConfigurationSerializable> {
    @Suppress("UNCHECKED_CAST")
    override fun deserialize(type: Type, node: ConfigurationNode): ConfigurationSerializable {
        val clazz = GenericTypeReflector.erase(type) as Class<ConfigurationSerializable>

        try {
            val args = node.childrenMap().entries.associate { (key, child) ->
                key.toString() to fromRaw(child.raw())
            }

            return ConfigurationSerialization.deserializeObject(args, clazz)
                ?: throw SerializationException(
                    clazz,
                    "Could not deserialize ${clazz.name} via ConfigurationSerializable",
                )
        } catch (e: Throwable) {
            if (e is SerializationException) throw e

            throw SerializationException(
                clazz,
                "Could not deserialize ${clazz.name} via ConfigurationSerializable",
                e,
            )
        }
    }

    @Suppress("OverrideOnly")
    override fun serialize(type: Type, obj: ConfigurationSerializable?, node: ConfigurationNode) {
        if (obj == null) {
            node.raw(null)

            return
        }

        writeMap(node, obj.serialize())
    }

    private fun write(node: ConfigurationNode, value: Any?) {
        when (value) {
            is ConfigurationSerializable -> writeSerializable(node, value)
            is Map<*, *> -> writeMap(node, value)
            is Iterable<*> -> writeList(node, value)
            else -> node.set(value)
        }
    }

    private fun writeSerializable(node: ConfigurationNode, value: ConfigurationSerializable) {
        val alias = ConfigurationSerialization.getAlias(value.javaClass)

        if (ConfigurationSerialization.getClassByAlias(alias) == null) {
            writeMap(node, value.serialize())
        } else {
            writeAliased(node, alias, value.serialize())
        }
    }

    private fun writeAliased(node: ConfigurationNode, alias: String, form: Map<String, Any?>) {
        writeMap(node, mapOf(ConfigurationSerialization.SERIALIZED_TYPE_KEY to alias) + form)
    }

    private fun writeMap(node: ConfigurationNode, map: Map<*, *>) {
        node.raw(emptyMap<Any, Any>())

        for ((key, value) in map) {
            write(node.node(key), value)
        }
    }

    private fun writeList(node: ConfigurationNode, list: Iterable<*>) {
        node.raw(emptyList<Any>())

        for (element in list) {
            write(node.appendListNode(), element)
        }
    }

    private fun fromRaw(value: Any?): Any? {
        return when (value) {
            is Map<*, *> -> fromRawMap(value)
            is Iterable<*> -> value.map { element -> fromRaw(element) }
            else -> value
        }
    }

    private fun fromRawMap(map: Map<*, *>): Any {
        val alias = map[ConfigurationSerialization.SERIALIZED_TYPE_KEY]?.toString()

        if (alias == null) {
            return map.entries.associate { (key, value) -> key to fromRaw(value) }
        }

        val args = map.entries.associate { (key, value) -> key.toString() to fromRaw(value) }
        val clazz = ConfigurationSerialization.getClassByAlias(alias)
            ?: throw SerializationException("Unknown serialized type '$alias'")

        return ConfigurationSerialization.deserializeObject(args, clazz)
            ?: throw SerializationException("Could not deserialize '$alias'")
    }
}
