package dev.slne.surf.api.config.serializer.collection.map

import dev.slne.surf.api.config.serializer.SurfConfigSerializer
import io.leangen.geantyref.TypeToken
import net.kyori.adventure.text.logger.slf4j.ComponentLogger
import org.spongepowered.configurate.BasicConfigurationNode
import org.spongepowered.configurate.ConfigurationNode
import org.spongepowered.configurate.ConfigurationOptions
import org.spongepowered.configurate.serialize.SerializationException
import org.spongepowered.configurate.serialize.TypeSerializer
import org.spongepowered.configurate.serialize.TypeSerializerCollection
import java.lang.reflect.AnnotatedParameterizedType
import java.lang.reflect.AnnotatedType

/**
 * Fault-tolerant Configurate serializer for maps.
 *
 * Invalid individual entries are logged and skipped instead of failing the entire map.
 * If [ThrowExceptions] is present on the map type, this serializer delegates to Configurate's
 * default map serializer and preserves the default exception behavior.
 */
@SurfConfigSerializer
internal class MapSerializer : TypeSerializer.Annotated<Map<*, *>> {
    companion object {
        private val logger = ComponentLogger.logger()

        /**
         * The type of every map, used to look up Configurate's own map serializer.
         */
        val TYPE = object : TypeToken<Map<*, *>>() {}
    }

    private val fallback = requireNotNull(TypeSerializerCollection.defaults().get(TYPE)) {
        "Could not find default Map<?, ?> serializer"
    }

    /**
     * Deserializes a map while skipping entries whose key or value cannot be deserialized.
     *
     * If [ThrowExceptions] is present on [type], the default Configurate map serializer is used.
     */
    override fun deserialize(type: AnnotatedType, node: ConfigurationNode): Map<*, *> {
        if (type.isAnnotationPresent(ThrowExceptions::class.java)) {
            return fallback.deserialize(type, node)
        }

        val map = linkedMapOf<Any, Any>()
        val rawType = type.type

        if (!node.isMap) {
            return map
        }

        if (type !is AnnotatedParameterizedType) {
            throw SerializationException(rawType, "Raw types are not supported for collections")
        }

        val args = type.annotatedActualTypeArguments

        if (args.size != 2) {
            throw SerializationException(rawType, "Map expected two type arguments!")
        }

        val keyType = args[0]
        val valueType = args[1]

        val keySerializer = node.options().serializers().get(keyType)
            ?: throw SerializationException(
                rawType,
                "No type serializer available for key type $keyType",
            )

        val valueSerializer = node.options().serializers().get(valueType)
            ?: throw SerializationException(
                rawType,
                "No type serializer available for value type $valueType",
            )

        val writeKeyBack = keyType.isAnnotationPresent(WriteKeyBack::class.java)
        val keyNode = BasicConfigurationNode.root(node.options())
        val keysToClear = mutableSetOf<Any>()

        for ((rawKey, valueNode) in node.childrenMap()) {
            val deserializedKey = deserializePart(
                keyType,
                keySerializer,
                "key",
                keyNode.set(rawKey),
                node.path(),
            )

            val deserializedValue = deserializePart(
                valueType,
                valueSerializer,
                "value",
                valueNode,
                valueNode.path(),
            )

            if (deserializedKey == null || deserializedValue == null) {
                continue
            }

            if (writeKeyBack) {
                val shouldKeep = serializePart(
                    keyType,
                    keySerializer,
                    deserializedKey,
                    "key",
                    keyNode,
                    node.path(),
                )

                val writtenKey = requireNotNull(keyNode.raw()) { "Key must not be null!" }

                if (shouldKeep && rawKey != writtenKey) {
                    keysToClear += rawKey
                }
            }

            map[deserializedKey] = deserializedValue
        }


        if (writeKeyBack) {
            for (keyToClear in keysToClear) {
                node.node(keyToClear).raw(null)
            }
        }

        return map
    }

    /**
     * Serializes a map into [node].
     *
     * Removes every child of [node] that was not written from [obj], except children whose key or
     * value does not deserialize, which [deserialize] skips, and children of keys in [obj] that
     * failed to serialize.
     */
    override fun serialize(type: AnnotatedType, obj: Map<*, *>?, node: ConfigurationNode) {
        if (type.isAnnotationPresent(ThrowExceptions::class.java)) {
            fallback.serialize(type, obj, node)

            return
        }

        val rawType = type.type

        if (type !is AnnotatedParameterizedType) {
            throw SerializationException(rawType, "Raw types are not supported for collections")
        }

        val args = type.annotatedActualTypeArguments

        if (args.size != 2) {
            throw SerializationException(rawType, "Map expected two type arguments!")
        }

        val keyType = args[0]
        val valueType = args[1]

        val keySerializer = node.options().serializers().get(keyType)
            ?: throw SerializationException(
                rawType,
                "No type serializer available for key type $keyType",
            )

        val valueSerializer = node.options().serializers().get(valueType)
            ?: throw SerializationException(
                rawType,
                "No type serializer available for value type $valueType",
            )

        if (!node.isMap) {
            node.raw(emptyMap<Any, Any>())
        }

        val keyNode = BasicConfigurationNode.root(node.options())
        val writtenKeys = mutableSetOf<Any>()
        val unwritableKeys = mutableSetOf<Any?>()

        for ((key, value) in obj.orEmpty()) {
            if (!serializePart(keyType, keySerializer, key, "key", keyNode, node.path())) {
                unwritableKeys += key

                continue
            }

            val keyObj = requireNotNull(keyNode.raw()) { "Key must not be null!" }
            val child = node.node(keyObj)

            serializePart(valueType, valueSerializer, value, "value", child, child.path())
            writtenKeys += keyObj
        }

        val staleKeys = mutableListOf<Any>()

        for ((rawKey, valueNode) in node.childrenMap()) {
            if (rawKey in writtenKeys) {
                continue
            }

            val key = deserializeOrNull(keyType, keySerializer, keyNode.set(rawKey))
            val value = deserializeOrNull(valueType, valueSerializer, valueNode)

            if (key == null || value == null || key in unwritableKeys) {
                continue
            }

            staleKeys += rawKey
        }

        for (staleKey in staleKeys) {
            node.removeChild(staleKey)
        }
    }

    /**
     * Returns an empty linked map for missing map values.
     */
    override fun emptyValue(type: AnnotatedType, options: ConfigurationOptions): Map<*, *> {
        if (type.isAnnotationPresent(ThrowExceptions::class.java)) {
            return fallback.emptyValue(type, options) ?: linkedMapOf<Any, Any>()
        }

        return linkedMapOf<Any, Any>()
    }

    private fun deserializePart(
        type: AnnotatedType,
        serializer: TypeSerializer<*>,
        mapPart: String,
        node: ConfigurationNode,
        path: Any,
    ): Any? {
        return try {
            serializer.deserialize(type, node)
        } catch (e: SerializationException) {
            e.initPath(node::path)
            logger.error(
                "Could not deserialize {} {} into {} at {}: {}",
                mapPart,
                node.raw(),
                type,
                path,
                e.rawMessage(),
            )
            null
        }
    }

    private fun deserializeOrNull(
        type: AnnotatedType,
        serializer: TypeSerializer<*>,
        node: ConfigurationNode,
    ): Any? {
        return try {
            serializer.deserialize(type, node)
        } catch (_: SerializationException) {
            null
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun serializePart(
        type: AnnotatedType,
        serializer: TypeSerializer<*>,
        obj: Any?,
        mapPart: String,
        node: ConfigurationNode,
        path: Any,
    ): Boolean {
        return try {
            (serializer as TypeSerializer<Any?>).serialize(type, obj, node)
            true
        } catch (e: SerializationException) {
            e.initPath(node::path)
            logger.error(
                "Could not serialize {} {} from {} at {}: {}",
                mapPart,
                obj,
                type,
                path,
                e.rawMessage(),
            )
            false
        }
    }
}