package dev.slne.surf.api.nbt

import net.kyori.adventure.nbt.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/**
 * Checks that the string, list and compound getters of [FastCompoundBinaryTag] answer for missing
 * keys and mismatched types as the getters of Adventure's [CompoundBinaryTag] do.
 */
class FastCompoundBinaryTagGetterTest {

    private val stringList = ListBinaryTag.listBinaryTag(
        BinaryTagTypes.STRING,
        listOf(StringBinaryTag.stringBinaryTag("a")),
    )
    private val inner = CompoundBinaryTag.builder()
        .putInt("x", 1)
        .build()
    private val adventure = CompoundBinaryTag.builder()
        .putInt("count", 3)
        .putString("name", "surf")
        .put("list", stringList)
        .put("inner", inner)
        .build()

    private val fallbackList = ListBinaryTag.listBinaryTag(
        BinaryTagTypes.INT,
        listOf(IntBinaryTag.intBinaryTag(7)),
    )
    private val fallbackCompound = CompoundBinaryTag.builder()
        .putInt("fallback", 1)
        .build()

    private fun forEachTag(check: (FastCompoundBinaryTag) -> Unit) {
        for (concurrent in listOf(false, true)) {
            check(adventure.fast(concurrent = concurrent))
        }
    }

    @Test
    fun `present keys return their value`() = forEachTag { fast ->
        assertEquals("surf", fast.getString("name"))
        assertEquals("surf", fast.getString("name", defaultValue = null))
        assertEquals(stringList, fast.getList("list"))
        assertEquals(stringList, fast.getList("list", defaultValue = null))
        assertEquals(stringList, fast.getList("list", BinaryTagTypes.STRING))
        assertEquals(stringList, fast.getList("list", BinaryTagTypes.STRING, defaultValue = null))
        assertEquals(inner, fast.getCompound("inner"))
        assertEquals(inner, fast.getCompound("inner", defaultValue = null))
    }

    @Test
    fun `one-argument getters return an empty value for a missing key`() = forEachTag { fast ->
        assertEquals(adventure.getString("missing"), fast.getString("missing"))
        assertEquals(adventure.getList("missing"), fast.getList("missing"))
        assertEquals(
            adventure.getList("missing", BinaryTagTypes.STRING),
            fast.getList("missing", BinaryTagTypes.STRING),
        )
        assertEquals(adventure.getCompound("missing"), fast.getCompound("missing"))
    }

    @Test
    fun `one-argument getters return an empty value for a wrong type`() = forEachTag { fast ->
        assertEquals(adventure.getString("count"), fast.getString("count"))
        assertEquals(adventure.getList("count"), fast.getList("count"))
        assertEquals(
            adventure.getList("count", BinaryTagTypes.STRING),
            fast.getList("count", BinaryTagTypes.STRING),
        )
        assertEquals(adventure.getCompound("count"), fast.getCompound("count"))
    }

    @Test
    fun `typed getList returns an empty list for another element type`() = forEachTag { fast ->
        assertEquals(
            adventure.getList("list", BinaryTagTypes.INT),
            fast.getList("list", BinaryTagTypes.INT),
        )
    }

    @Test
    fun `null default returns null for a missing key`() = forEachTag { fast ->
        assertNull(fast.getString("missing", defaultValue = null))
        assertNull(fast.getList("missing", defaultValue = null))
        assertNull(fast.getList("missing", BinaryTagTypes.STRING, defaultValue = null))
        assertNull(fast.getCompound("missing", defaultValue = null))
    }

    @Test
    fun `null default returns null for a wrong type`() = forEachTag { fast ->
        assertNull(fast.getString("count", defaultValue = null))
        assertNull(fast.getList("count", defaultValue = null))
        assertNull(fast.getList("count", BinaryTagTypes.STRING, defaultValue = null))
        assertNull(fast.getList("list", BinaryTagTypes.INT, defaultValue = null))
        assertNull(fast.getCompound("count", defaultValue = null))
    }

    @Test
    fun `non-null default is returned for a missing key or a wrong type`() = forEachTag { fast ->
        assertEquals("other", fast.getString("missing", defaultValue = "other"))
        assertEquals("other", fast.getString("count", defaultValue = "other"))
        assertSame(fallbackList, fast.getList("missing", defaultValue = fallbackList))
        assertSame(fallbackList, fast.getList("count", defaultValue = fallbackList))
        assertSame(
            fallbackList,
            fast.getList("list", BinaryTagTypes.INT, defaultValue = fallbackList),
        )
        assertSame(fallbackCompound, fast.getCompound("missing", defaultValue = fallbackCompound))
        assertSame(fallbackCompound, fast.getCompound("count", defaultValue = fallbackCompound))
    }
}
