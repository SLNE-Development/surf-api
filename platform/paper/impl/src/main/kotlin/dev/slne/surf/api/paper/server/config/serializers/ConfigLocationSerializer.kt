package dev.slne.surf.api.paper.server.config.serializers

import dev.slne.surf.api.config.serializer.SurfConfigSerializer
import dev.slne.surf.api.paper.config.type.ConfigLocation
import io.papermc.paper.math.Position
import net.kyori.adventure.key.Key
import org.bukkit.NamespacedKey
import org.spongepowered.configurate.ConfigurationNode
import org.spongepowered.configurate.serialize.SerializationException
import org.spongepowered.configurate.serialize.TypeSerializer
import java.lang.reflect.Type

/**
 * Reads and writes a [ConfigLocation] as `world_key`, `x`, `y`, `z`, `yaw` and `pitch` without
 * looking up its world.
 *
 * The keys match the form Paper writes for a [org.bukkit.Location], so both look the same in a
 * file.
 */
@SurfConfigSerializer
internal class ConfigLocationSerializer : TypeSerializer<ConfigLocation> {

    override fun deserialize(type: Type, node: ConfigurationNode): ConfigLocation {
        val form = node.raw() as? Map<*, *>
            ?: throw SerializationException(type, "a location must be a map")
        val worldKeyText = form[WORLD_KEY]?.toString()
            ?: throw SerializationException(type, "'$WORLD_KEY' is missing")
        val worldKey = NamespacedKey.fromString(worldKeyText)
            ?: throw SerializationException(type, "'$worldKeyText' is not a valid world key")

        return ConfigLocation(
            worldKey = Key.key(worldKey.namespace(), worldKey.value()),
            position = Position.fine(
                form.requiredNumber("x", type),
                form.requiredNumber("y", type),
                form.requiredNumber("z", type),
            ),
            yaw = (form.number("yaw", type) ?: 0.0).toFloat(),
            pitch = (form.number("pitch", type) ?: 0.0).toFloat(),
        )
    }

    override fun serialize(type: Type, obj: ConfigLocation?, node: ConfigurationNode) {
        if (obj == null) {
            node.raw(null)

            return
        }

        node.raw(emptyMap<Any, Any>())
        node.node(WORLD_KEY).set(obj.worldKey.asString())
        node.node("x").set(obj.position.x())
        node.node("y").set(obj.position.y())
        node.node("z").set(obj.position.z())
        node.node("yaw").set(obj.yaw)
        node.node("pitch").set(obj.pitch)
    }

    private fun Map<*, *>.requiredNumber(name: String, type: Type): Double {
        return number(name, type) ?: throw SerializationException(type, "'$name' is missing")
    }

    private fun Map<*, *>.number(name: String, type: Type): Double? {
        val value = this[name] ?: return null

        return (value as? Number)?.toDouble()
            ?: value.toString().toDoubleOrNull()
            ?: throw SerializationException(type, "'$name' is not a number")
    }

    private companion object {

        const val WORLD_KEY = "world_key"
    }
}
