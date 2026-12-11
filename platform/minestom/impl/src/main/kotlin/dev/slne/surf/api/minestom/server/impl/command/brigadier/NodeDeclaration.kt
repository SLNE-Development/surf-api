package dev.slne.surf.api.minestom.server.impl.command.brigadier

import dev.slne.surf.api.minestom.command.argument.ArgumentDefinition
import dev.slne.surf.api.minestom.command.argument.ArgumentKind
import dev.slne.surf.api.minestom.command.argument.SuggestionMode
import dev.slne.surf.api.minestom.server.impl.command.baseKind
import net.kyori.adventure.key.Key
import net.minestom.server.command.ArgumentParserType
import net.minestom.server.command.builder.arguments.Argument
import net.minestom.server.command.builder.arguments.ArgumentType
import net.minestom.server.command.builder.arguments.minecraft.SuggestionType
import net.minestom.server.registry.BuiltinRegistries
import net.minestom.server.registry.RegistryKey

/**
 * How an argument node is declared to the client: the vanilla [parser], its serialized
 * [properties] and the [suggestionsType] that selects the source of suggestions.
 *
 * A `null` [suggestionsType] leaves the suggestions to the client's parser. Equality compares
 * [properties] by content.
 */
internal data class NodeDeclaration(
    val parser: ArgumentParserType,
    val properties: ByteArray?,
    val suggestionsType: String? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is NodeDeclaration) return false

        return parser == other.parser &&
            properties.contentEquals(other.properties) &&
            suggestionsType == other.suggestionsType
    }

    override fun hashCode(): Int {
        var result = parser.hashCode()
        result = 31 * result + properties.contentHashCode()

        return 31 * result + suggestionsType.hashCode()
    }
}

/**
 * Derives the [NodeDeclaration] of an argument definition.
 *
 * A declaration is protocol data only; the server parses input with the argument's own Brigadier
 * type. For most kinds the parser and properties are read from an equivalent native Minestom
 * argument, and the remaining kinds name their parser directly. Declarations are derived on every
 * call and not cached, so no definition, and with it no plugin class loader, is retained. Safe to
 * call from any thread.
 */
internal class NodeDeclarations {

    /**
     * Returns the declaration of [definition].
     *
     * The suggestions type is `ask_server` when the definition has a custom suggestion provider or
     * its kind is one whose suggestions the client cannot produce itself, and the native one
     * otherwise.
     */
    fun of(definition: ArgumentDefinition<*>): NodeDeclaration {
        val base = baseDeclarationOf(definition)
        val server = definition.suggestions != SuggestionMode.BuiltIns ||
            computesSuggestions(definition.kind)

        return if (server) base.copy(
            suggestionsType = SuggestionType.ASK_SERVER.identifier,
        ) else base
    }

    /**
     * Whether suggestions for [kind] must come from the server.
     *
     * These kinds are declared as `ask_server` even without a suggestion provider.
     */
    private fun computesSuggestions(kind: ArgumentKind<*>): Boolean {
        return when (kind.baseKind()) {
            ArgumentKind.Sound,
            ArgumentKind.PotionEffect,
            ArgumentKind.Biome,
            ArgumentKind.Enchantment,
            is ArgumentKind.Resource<*>,
            ArgumentKind.Instance,
            ArgumentKind.Player,
            is ArgumentKind.Players,
            ArgumentKind.Entity,
            is ArgumentKind.Entities,
            is ArgumentKind.MultiLiteral,
            is ArgumentKind.Enum<*>,
                -> true

            else -> false
        }
    }

    private fun baseDeclarationOf(definition: ArgumentDefinition<*>): NodeDeclaration {
        return when (val kind = definition.kind) {
            // Declared directly because the native Minestom argument would name a different parser.
            ArgumentKind.Rotation -> NodeDeclaration(ArgumentParserType.ROTATION, null)
            ArgumentKind.Angle -> NodeDeclaration(ArgumentParserType.ANGLE, null)
            ArgumentKind.Axis -> NodeDeclaration(ArgumentParserType.SWIZZLE, null)
            ArgumentKind.GameMode -> NodeDeclaration(ArgumentParserType.GAMEMODE, null)

            ArgumentKind.SignedMessage -> NodeDeclaration(ArgumentParserType.MESSAGE, null)

            // A custom argument is declared as its base.
            is ArgumentKind.Custom<*, *> -> baseDeclarationOf(kind.base)

            else -> nativeFor(definition).let { native ->
                NodeDeclaration(
                    parser = native.parser(),
                    properties = native.nodeProperties(),
                    suggestionsType = native.suggestionType()?.identifier,
                )
            }
        }
    }

    private fun nativeFor(definition: ArgumentDefinition<*>): Argument<*> {
        val name = definition.nodeName

        return when (val kind = definition.kind) {
            ArgumentKind.Boolean -> ArgumentType.Boolean(name)
            is ArgumentKind.Integer -> ArgumentType.Integer(name).min(kind.min).max(kind.max)
            is ArgumentKind.Long -> ArgumentType.Long(name).min(kind.min).max(kind.max)
            is ArgumentKind.Float -> ArgumentType.Float(name).min(kind.min).max(kind.max)
            is ArgumentKind.Double -> ArgumentType.Double(name).min(kind.min).max(kind.max)

            ArgumentKind.Word -> ArgumentType.Word(name)
            ArgumentKind.Text -> ArgumentType.String(name)
            ArgumentKind.GreedyString -> ArgumentType.StringArray(name)
            is ArgumentKind.Literal -> ArgumentType.Literal(kind.literal)
            // Declared as a word whose accepted values the client requests from the server.
            is ArgumentKind.MultiLiteral -> ArgumentType.Word(name)
            is ArgumentKind.Enum<*> -> ArgumentType.Word(name)

            ArgumentKind.Uuid -> ArgumentType.UUID(name)
            ArgumentKind.IntegerRange -> ArgumentType.IntRange(name)
            ArgumentKind.FloatRange -> ArgumentType.FloatRange(name)
            // Minestom's command argument has no parser to declare; the raw type is a greedy
            // string.
            ArgumentKind.Command -> ArgumentType.StringArray(name)

            ArgumentKind.Player -> ArgumentType.Entity(name).singleEntity(true).onlyPlayers(true)
            is ArgumentKind.Players -> ArgumentType.Entity(name).singleEntity(false).onlyPlayers(
                true,
            )

            ArgumentKind.Entity -> ArgumentType.Entity(name).singleEntity(true).onlyPlayers(false)
            is ArgumentKind.Entities -> ArgumentType.Entity(name).singleEntity(false).onlyPlayers(
                false,
            )

            ArgumentKind.EntityType -> ArgumentType.EntityType(name)

            ArgumentKind.Position -> ArgumentType.RelativeVec3(name)
            ArgumentKind.Position2D -> ArgumentType.RelativeVec2(name)
            ArgumentKind.BlockPosition -> ArgumentType.RelativeBlockPosition(name)

            ArgumentKind.ResourceLocation -> ArgumentType.Key(name)
            ArgumentKind.Time -> ArgumentType.Time(name)
            ArgumentKind.TeamColor -> ArgumentType.TeamColor(name)
            ArgumentKind.Particle -> ArgumentType.Particle(name)

            // Sound and potion effect are declared as resource locations.
            ArgumentKind.Sound -> ArgumentType.Key(name)
            ArgumentKind.PotionEffect -> ArgumentType.Key(name)
            ArgumentKind.Biome -> ArgumentType.Resource(name, BuiltinRegistries.BIOME.name())
            ArgumentKind.Enchantment ->
                ArgumentType.Resource(name, BuiltinRegistries.ENCHANTMENT.name())

            is ArgumentKind.Resource<*> -> resourceOf(name, kind.registry.key())
            ArgumentKind.Instance -> ArgumentType.Word(name)

            // A list is declared as one greedy string that the server splits.
            is ArgumentKind.List<*> -> ArgumentType.StringArray(name)

            ArgumentKind.Rotation,
            ArgumentKind.Angle,
            ArgumentKind.Axis,
            ArgumentKind.GameMode,
            ArgumentKind.SignedMessage,
            is ArgumentKind.Custom<*, *>,
                -> error("Kind ${definition.kind} declares its parser directly")
        }
    }

    /**
     * Declares an entry of the registry named [registryKey].
     *
     * The vanilla `resource` parser makes the client look the registry up, and a client that does
     * not hold it disconnects when it receives the command tree. Only the built-in registries are
     * known to every client; entries of any other registry are declared as resource locations.
     */
    private fun resourceOf(name: String, registryKey: Key): Argument<*> {
        if (registryKey in builtInRegistryKeys) {
            return ArgumentType.Resource(name, registryKey.asString())
        }

        return ArgumentType.Key(name)
    }

    private companion object {
        /**
         * Keys of [BuiltinRegistries] that exist on the server only. The vanilla client has no
         * registry for them.
         */
        val serverOnlyRegistryKeys: Set<Key> = setOf(
            BuiltinRegistries.BLOCK_SOUND_TYPE.key(),
            BuiltinRegistries.FEATURE_FLAG.key(),
            BuiltinRegistries.CLOCK_TIME_MARKER.key(),
        )

        /**
         * Keys of the registries every client holds: the constants of [BuiltinRegistries] without
         * [serverOnlyRegistryKeys].
         */
        val builtInRegistryKeys: HashSet<Key> = BuiltinRegistries::class.java.fields
            .mapNotNull { field -> (field.get(null) as? RegistryKey<*>)?.key() }
            .filterNotTo(HashSet()) { key -> key in serverOnlyRegistryKeys }
    }
}
