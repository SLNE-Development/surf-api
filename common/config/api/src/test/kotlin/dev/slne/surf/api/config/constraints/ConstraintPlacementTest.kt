package dev.slne.surf.api.config.constraints

import dev.slne.surf.api.config.serializer.ConfigObjectMappers
import dev.slne.surf.api.config.type.BooleanOrDefault
import dev.slne.surf.api.config.type.StringOrDefault
import org.spongepowered.configurate.BasicConfigurationNode
import org.spongepowered.configurate.ConfigurationNode
import org.spongepowered.configurate.ConfigurationOptions
import org.spongepowered.configurate.serialize.SerializationException
import org.spongepowered.configurate.serialize.TypeSerializerCollection
import kotlin.test.*

class ConstraintPlacementTest {

    private val factory = ConfigObjectMappers.createFactory()

    @Test
    fun `NotBlank rejects a blank StringOrDefault`() {
        val node = nodeOf("name" to "   ")

        val failure = assertFailsWith<SerializationException> {
            factory.get(BlankChecked::class.java).load(node)
        }

        assertContains(failure.message.orEmpty(), "must not be blank")
    }

    @Test
    fun `NotBlank accepts a defined and an undefined StringOrDefault`() {
        val mapper = factory.get(BlankChecked::class.java)

        assertEquals(
            BlankChecked(StringOrDefault.of("lobby")),
            mapper.load(nodeOf("name" to "lobby")),
        )
        assertEquals(
            BlankChecked(StringOrDefault.USE_DEFAULT),
            mapper.load(nodeOf("name" to "__default__")),
        )
    }

    @Test
    fun `Trimmed rejects a StringOrDefault with surrounding whitespace`() {
        val mapper = factory.get(TrimChecked::class.java)

        val failure = assertFailsWith<SerializationException> {
            mapper.load(nodeOf("name" to " lobby "))
        }

        assertContains(failure.message.orEmpty(), "leading or trailing whitespace")
        assertEquals(
            TrimChecked(StringOrDefault.of("lobby")),
            mapper.load(nodeOf("name" to "lobby")),
        )
    }

    @Test
    fun `NotBlank still rejects a blank String`() {
        assertFailsWith<SerializationException> {
            factory.get(BlankString::class.java).load(nodeOf("name" to " "))
        }
    }

    @Test
    fun `a constraint on a type without a matching factory fails the mapper build`() {
        val failure = assertFailsWith<SerializationException> {
            factory.get(MisplacedNotBlank::class.java)
        }

        assertContains(failure.message.orEmpty(), "@NotBlank cannot be applied to int, only to")
    }

    @Test
    fun `a constraint on a wrapper type its factories do not cover fails the mapper build`() {
        val failure = assertFailsWith<SerializationException> {
            factory.get(MisplacedMinLength::class.java)
        }

        assertContains(
            failure.message.orEmpty(),
            "@MinLength cannot be applied to ${BooleanOrDefault::class.java.name}, only to",
        )
    }

    @Test
    fun `a constraint on a supported type builds a mapper`() {
        assertNotNull(factory.get(Supported::class.java))
    }

    private fun nodeOf(vararg entries: Pair<String, String>): ConfigurationNode {
        val serializers = TypeSerializerCollection.builder()
            .register(StringOrDefault::class.java, StringOrDefault.Serializer())
            .build()
        val node = BasicConfigurationNode.root(
            ConfigurationOptions.defaults().serializers(serializers),
        )

        for ((key, value) in entries) {
            node.node(key).set(value)
        }

        return node
    }

    data class BlankChecked(@field:NotBlank val name: StringOrDefault)

    data class TrimChecked(@field:Trimmed val name: StringOrDefault)

    data class BlankString(@field:NotBlank val name: String)

    data class MisplacedNotBlank(@field:NotBlank val size: Int)

    data class MisplacedMinLength(@field:MinLength(1) val flag: BooleanOrDefault)

    data class Supported(
        @field:Range(min = 0.0, max = 1.0) val chance: Double,
        @field:MinSize(1) val names: List<String>,
        @field:MinLength(1) val label: StringOrDefault,
    )
}
