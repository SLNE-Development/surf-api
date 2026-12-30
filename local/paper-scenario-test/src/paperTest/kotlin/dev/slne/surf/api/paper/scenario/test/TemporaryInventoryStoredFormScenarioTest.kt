package dev.slne.surf.api.paper.scenario.test

import dev.slne.surf.api.paper.scenario.probe.ProbeProtocol
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.*
import java.util.zip.DeflaterOutputStream
import java.util.zip.GZIPOutputStream

/**
 * Checks on a real server that the stored form of a session gives every item back unchanged, and
 * that entries of both format versions upgrade items of an older data version.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TemporaryInventoryStoredFormScenarioTest {

    private lateinit var scenario: ScenarioServer
    private lateinit var sessions: TemporaryInventoryProbe

    private val probe get() = scenario.probe

    @BeforeAll
    fun startServer() {
        scenario = ScenarioServer.start()
        sessions = TemporaryInventoryProbe(scenario.server, scenario.probe)
    }

    @AfterAll
    fun stopServer() {
        if (::scenario.isInitialized) {
            scenario.close()
        }
    }

    @Test
    fun `a full inventory of items with much data returns equal and to its slots`() {
        assertRestored("Packed", emptySlots = "none")
    }

    @Test
    fun `empty slots stay empty while the other items return equal`() {
        assertRestored("Gappy", emptySlots = "0,7,20,37,40,42")
    }

    @Test
    fun `a version 1 entry upgrades items of an older data version`() {
        val slots = listOf(gzip(legacySword(damage = 5)), ByteArray(0), legacySword(damage = 9))

        assertUpgraded("LegacyOne", versionOneEntry(slots))
    }

    @Test
    fun `a version 2 entry upgrades items of an older data version`() {
        val slots = listOf(gzip(legacySword(damage = 5)), ByteArray(0), legacySword(damage = 9))

        assertUpgraded("LegacyTwo", versionTwoEntry(slots))
    }

    private fun assertRestored(name: String, emptySlots: String) {
        scenario.connect(name)
        probe.request("temp-fill-rich", name, emptySlots)

        val begin = sessions.begin(name, "probe:stored", "1:DIAMOND_PICKAXE:1")
        assertTrue(begin.startsWith("started "), begin)
        assertTrue(sessions.end(name))

        assertEquals("none", probe.request("temp-compare", name))
    }

    /**
     * Stores [entry] for a new player, ends its session by quitting and checks the two swords after
     * the next join.
     */
    private fun assertUpgraded(name: String, entry: ByteArray) {
        val bot = scenario.connect(name)
        probe.request("temp-store-entry", name, Base64.getEncoder().encodeToString(entry))

        val beforeQuit = scenario.server.mark()
        bot.disconnect()
        probe.awaitEvent(ProbeProtocol.QUIT, name, beforeQuit)
        scenario.connect(name)

        assertEquals("DIAMOND_SWORD:5", probe.request("temp-damage", name, 0))
        assertEquals("none", probe.request("temp-damage", name, 1))
        assertEquals("DIAMOND_SWORD:9", probe.request("temp-damage", name, 2))
    }

    /**
     * The uncompressed NBT of a diamond sword as Minecraft 1.20.1 stored items, before data
     * components.
     */
    private fun legacySword(damage: Int): ByteArray {
        return written {
            writeByte(TAG_COMPOUND)
            writeUTF("")
            writeByte(TAG_INT)
            writeUTF("DataVersion")
            writeInt(DATA_VERSION_1_20_1)
            writeByte(TAG_STRING)
            writeUTF("id")
            writeUTF("minecraft:diamond_sword")
            writeByte(TAG_BYTE)
            writeUTF("Count")
            writeByte(1)
            writeByte(TAG_COMPOUND)
            writeUTF("tag")
            writeByte(TAG_INT)
            writeUTF("Damage")
            writeInt(damage)
            writeByte(TAG_END)
            writeByte(TAG_END)
        }
    }

    private fun versionOneEntry(slots: List<ByteArray>): ByteArray {
        return entry(version = 1) {
            writeInt(slots.size)

            for (slot in slots) {
                writeBlob(slot)
            }
        }
    }

    private fun versionTwoEntry(slots: List<ByteArray>): ByteArray {
        val block = written {
            writeInt(slots.size)

            for (slot in slots) {
                writeBlob(slot)
            }
        }
        val compressed = ByteArrayOutputStream()
        DeflaterOutputStream(compressed).use { it.write(block) }

        return entry(version = 2) {
            writeInt(block.size)
            writeBlob(compressed.toByteArray())
        }
    }

    private fun entry(version: Int, writeSlots: DataOutputStream.() -> Unit): ByteArray {
        return written {
            writeInt(version)
            writeInt(1)
            writeLong(1)
            writeLong(version.toLong())
            writeUTF("SurfScenarioProbe")
            writeUTF("probe:legacy")
            writeInt(0)
            writeSlots()
            writeBlob(ByteArray(0))
            writeInt(0)
        }
    }

    private fun DataOutputStream.writeBlob(bytes: ByteArray) {
        writeInt(bytes.size)
        write(bytes)
    }

    private fun gzip(bytes: ByteArray): ByteArray {
        val compressed = ByteArrayOutputStream()
        GZIPOutputStream(compressed).use { it.write(bytes) }

        return compressed.toByteArray()
    }

    private fun written(write: DataOutputStream.() -> Unit): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use(write)

        return bytes.toByteArray()
    }

    private companion object {
        const val DATA_VERSION_1_20_1 = 3465

        const val TAG_END = 0
        const val TAG_BYTE = 1
        const val TAG_INT = 3
        const val TAG_STRING = 8
        const val TAG_COMPOUND = 10
    }
}
