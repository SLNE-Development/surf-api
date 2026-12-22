package dev.slne.surf.redis.sync

import dev.slne.surf.redis.repro.ReproRedis
import dev.slne.surf.redis.repro.awaitCondition
import dev.slne.surf.redis.repro.rawList
import dev.slne.surf.redis.sync.list.SyncList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * Verifies that an optimistic write which fails before it reaches Redis leaves the local view equal
 * to the state Redis holds.
 */
class FailedLocalMutationTest {

    @Test
    fun `a removeIf whose predicate throws after a removal converges`() {
        withList(Int.serializer()) { list, remoteList ->
            assertFailsWith<IllegalStateException> {
                list.removeIf { element ->
                    check(element != FAILING_ELEMENT)
                    true
                }
            }

            assertEquals(INITIAL.map(Int::toString), remoteList(), "control: Redis is unchanged")

            assertConverged(list, remoteList)
        }
    }

    @Test
    fun `a removeIfAndAwait whose predicate throws after a removal converges`() {
        withList(Int.serializer()) { list, remoteList ->
            assertFailsWith<IllegalStateException> {
                runBlocking {
                    list.removeIfAndAwait { element ->
                        check(element != FAILING_ELEMENT)
                        true
                    }
                }
            }

            assertEquals(INITIAL.map(Int::toString), remoteList(), "control: Redis is unchanged")

            assertConverged(list, remoteList)
        }
    }

    @Test
    fun `a set of an element that cannot be encoded leaves the local list unchanged`() {
        withList(FailingSerializer) { list, remoteList ->
            assertFailsWith<SerializationException> {
                list[0] = UNENCODABLE_ELEMENT
            }

            assertEquals(INITIAL.map(Int::toString), remoteList(), "control: Redis is unchanged")
            assertEquals(INITIAL, list.snapshot())
        }
    }

    private fun assertConverged(list: SyncList<Int>, remoteList: () -> List<String>) {
        val converged = awaitCondition(CONVERGENCE_TIMEOUT) {
            list.snapshot().map(Int::toString) == remoteList()
        }

        assertTrue(
            converged,
            "local list is ${list.snapshot()} but Redis holds ${remoteList()} " +
                "$CONVERGENCE_TIMEOUT after the predicate failed",
        )
    }

    private fun withList(
        serializer: KSerializer<Int>,
        test: (list: SyncList<Int>, remoteList: () -> List<String>) -> Unit,
    ) {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("failed-local-list")
            lateinit var list: SyncList<Int>
            val api = nodes.connect("node-a") { list = createSyncList(id, serializer) }
            val dataKey = "surf-redis:sync:list:$id:snapshot"

            runBlocking {
                for (element in INITIAL) {
                    list.addAndAwait(element)
                }
            }

            test(list) { api.rawList(dataKey) }
        }
    }

    /**
     * Encodes every number but [UNENCODABLE_ELEMENT].
     */
    private object FailingSerializer : KSerializer<Int> {
        override val descriptor: SerialDescriptor =
            PrimitiveSerialDescriptor("Failing", PrimitiveKind.INT)

        override fun serialize(encoder: Encoder, value: Int) {
            if (value == UNENCODABLE_ELEMENT) {
                throw SerializationException("The element cannot be encoded.")
            }

            encoder.encodeInt(value)
        }

        override fun deserialize(decoder: Decoder): Int = decoder.decodeInt()
    }

    private companion object {
        val INITIAL = listOf(1, 2, 3)
        const val FAILING_ELEMENT = 2
        const val UNENCODABLE_ELEMENT = 4
        val CONVERGENCE_TIMEOUT = 5.seconds
    }
}
