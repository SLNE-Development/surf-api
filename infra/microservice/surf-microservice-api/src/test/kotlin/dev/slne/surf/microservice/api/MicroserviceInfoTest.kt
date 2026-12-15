package dev.slne.surf.microservice.api

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.io.path.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MicroserviceInfoTest {

    @ParameterizedTest
    @ValueSource(strings = ["punish", "surf-punish", "a1-b2-c3", "9"])
    fun `accepts valid names`(name: String) {
        assertEquals(name, info(name).name)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "",
            "Punish",
            "surf_punish",
            "-punish",
            "punish-",
            "surf--punish",
            "surf punish",
        ],
    )
    fun `rejects invalid names at construction`(name: String) {
        assertFailsWith<IllegalArgumentException> { info(name) }
    }

    @Test
    fun `accepts names up to the maximum length`() {
        val name = "a".repeat(MicroserviceInfo.MAX_NAME_LENGTH)

        assertEquals(name, info(name).name)
    }

    @Test
    fun `rejects names above the maximum length`() {
        assertFailsWith<IllegalArgumentException> {
            info("a".repeat(MicroserviceInfo.MAX_NAME_LENGTH + 1))
        }
    }

    private fun info(name: String) = MicroserviceInfo(name, Path("unused"))
}
