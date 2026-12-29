package dev.slne.surf.api.paper.serializer.bukkit.itemstack

import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import org.bukkit.inventory.ItemStack
import kotlin.test.*

class ItemStackSerializerTest {

    @Serializable
    private data class Holder<T : Any>(val value: T, val present: T?, val absent: T?)

    /**
     * What the mocked item codec writes for [item]; Paper's codec needs a running server.
     */
    private val bytes = byteArrayOf(31, -117, 8, 0, 127, -128, -1)
    private val item = mockk<ItemStack>()

    @BeforeTest
    fun mockItemCodec() {
        mockkStatic(ItemStack::class)
        every { item.serializeAsBytes() } returns bytes
        every { ItemStack.deserializeBytes(match { it.contentEquals(bytes) }) } returns item
    }

    @AfterTest
    fun restoreItemCodec() {
        unmockkStatic(ItemStack::class)
    }

    @Test
    fun `an item is a base64 string in every position`() {
        val json = "\"H4sIAH+A/w==\""

        assertJson(ItemStackSerializer, item, json)
        assertJson(ListSerializer(ItemStackSerializer), listOf(item, item), "[$json,$json]")
        assertJson(
            MapSerializer(String.serializer(), ItemStackSerializer),
            mapOf("key" to item),
            """{"key":$json}""",
        )
        assertJson(
            Holder.serializer(ItemStackSerializer),
            Holder(value = item, present = item, absent = null),
            """{"value":$json,"present":$json,"absent":null}""",
        )
    }

    @Test
    fun `an item that surf-api 3 wrote as a list of numbers still decodes`() {
        val json = "[31,-117,8,0,127,-128,-1]"

        assertEquals(item, Json.decodeFromString(ItemStackSerializer, json))
        assertEquals(
            item,
            Json.decodeFromJsonElement(ItemStackSerializer, Json.parseToJsonElement(json)),
        )
    }

    @Test
    fun `an item that is neither base64 nor a list of bytes is rejected`() {
        for (json in listOf("\"not base64\"", "[31,200]", "{}", "null")) {
            assertFailsWith<SerializationException>(json) {
                Json.decodeFromString(ItemStackSerializer, json)
            }
        }
    }

    private fun <T> assertJson(serializer: KSerializer<T>, value: T, json: String) {
        val element = Json.parseToJsonElement(json)

        assertEquals(json, Json.encodeToString(serializer, value))
        assertEquals(element, Json.encodeToJsonElement(serializer, value))
        assertEquals(value, Json.decodeFromString(serializer, json))
        assertEquals(value, Json.decodeFromJsonElement(serializer, element))
    }
}
