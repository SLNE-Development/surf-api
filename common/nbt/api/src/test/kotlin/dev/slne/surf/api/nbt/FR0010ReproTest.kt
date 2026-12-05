package dev.slne.surf.api.nbt

import net.kyori.adventure.nbt.BinaryTagTypes
import net.kyori.adventure.nbt.CompoundBinaryTag
import net.kyori.adventure.nbt.ListBinaryTag
import net.kyori.adventure.nbt.StringBinaryTag
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * FR-0010: the typed `getList(key, expectedType)` must test the list's element type, as Adventure's
 * `CompoundBinaryTag` does, not the list tag's own type.
 */
class FR0010ReproTest {

    private val stringList = ListBinaryTag.listBinaryTag(
        BinaryTagTypes.STRING,
        listOf(StringBinaryTag.stringBinaryTag("a")),
    )

    private val source = CompoundBinaryTag.builder()
        .put("l", stringList)
        .build()

    @Test
    fun `typed getList matches the element type like Adventure`() {
        for (concurrent in listOf(false, true)) {
            val fast = source.fast(concurrent)

            assertEquals(
                source.getList("l", BinaryTagTypes.STRING),
                fast.getList("l", BinaryTagTypes.STRING),
                "getList(\"l\", STRING) on a STRING list, concurrent=$concurrent",
            )
        }
    }

    @Test
    fun `typed getList rejects a list whose element type differs`() {
        for (concurrent in listOf(false, true)) {
            val fast = source.fast(concurrent)

            assertEquals(
                source.getList("l", BinaryTagTypes.LIST, null),
                fast.getList("l", BinaryTagTypes.LIST, null),
                "getList(\"l\", LIST) on a STRING list, concurrent=$concurrent",
            )
        }
    }
}
