package dev.slne.surf.api.config.environment

import java.util.*
import kotlin.test.*
import kotlin.time.Duration.Companion.seconds

/**
 * Verifies the required, optional and defaulted read families of [EnvironmentVariables], their
 * delegate counterparts, and that `sensitive` hides the value of every typed family but boolean.
 */
class EnvironmentVariablesTest {

    private enum class Mode {
        LOBBY,
        SURVIVAL,
    }

    private val id = UUID.fromString("4f1d6f5e-0d6b-4d0e-9a53-8a9d6f0c2b11")
    private val environment = EnvironmentVariables.from(
        mapOf(
            "STRING" to "text",
            "INT" to "42",
            "LONG" to "4200000000",
            "DOUBLE" to "1.5",
            "FLOAT" to "2.5",
            "BOOLEAN" to "TRUE",
            "ID" to id.toString(),
            "DURATION" to "30s",
            "ENUM" to "SURVIVAL",
        ),
    )

    @Test
    fun `required reads parse the present value`() {
        assertEquals("text", environment.required("STRING"))
        assertEquals(42, environment.int("INT"))
        assertEquals(4_200_000_000L, environment.long("LONG"))
        assertEquals(1.5, environment.double("DOUBLE"))
        assertEquals(2.5f, environment.float("FLOAT"))
        assertTrue(environment.boolean("BOOLEAN"))
        assertEquals(id, environment.uuid("ID"))
        assertEquals(30.seconds, environment.duration("DURATION"))
        assertEquals(Mode.SURVIVAL, environment.enum<Mode>("ENUM"))
    }

    @Test
    fun `required reads throw when the variable is missing`() {
        assertFailsWith<MissingEnvironmentVariableException> { environment.required("MISSING") }
        assertFailsWith<MissingEnvironmentVariableException> { environment.int("MISSING") }
        assertFailsWith<MissingEnvironmentVariableException> { environment.long("MISSING") }
        assertFailsWith<MissingEnvironmentVariableException> { environment.double("MISSING") }
        assertFailsWith<MissingEnvironmentVariableException> { environment.float("MISSING") }
        assertFailsWith<MissingEnvironmentVariableException> { environment.boolean("MISSING") }
        assertFailsWith<MissingEnvironmentVariableException> { environment.uuid("MISSING") }
        assertFailsWith<MissingEnvironmentVariableException> { environment.duration("MISSING") }
        assertFailsWith<MissingEnvironmentVariableException> { environment.enum<Mode>("MISSING") }
    }

    @Test
    fun `optional reads return null when the variable is missing`() {
        assertNull(environment.optional("MISSING"))
        assertNull(environment.optionalInt("MISSING"))
        assertNull(environment.optionalLong("MISSING"))
        assertNull(environment.optionalDouble("MISSING"))
        assertNull(environment.optionalFloat("MISSING"))
        assertNull(environment.optionalBoolean("MISSING"))
        assertNull(environment.optionalUuid("MISSING"))
        assertNull(environment.optionalDuration("MISSING"))
        assertNull(environment.optionalEnum<Mode>("MISSING"))
    }

    @Test
    fun `optional reads parse the present value`() {
        assertEquals("text", environment.optional("STRING"))
        assertEquals(42, environment.optionalInt("INT"))
        assertEquals(4_200_000_000L, environment.optionalLong("LONG"))
        assertEquals(1.5, environment.optionalDouble("DOUBLE"))
        assertEquals(2.5f, environment.optionalFloat("FLOAT"))
        assertEquals(true, environment.optionalBoolean("BOOLEAN"))
        assertEquals(id, environment.optionalUuid("ID"))
        assertEquals(30.seconds, environment.optionalDuration("DURATION"))
        assertEquals(Mode.SURVIVAL, environment.optionalEnum<Mode>("ENUM"))
    }

    @Test
    fun `defaulted reads return the default when the variable is missing`() {
        assertEquals("fallback", environment.stringOr("MISSING", default = "fallback"))
        assertEquals(7, environment.intOr("MISSING", 7))
        assertEquals(8L, environment.longOr("MISSING", 8L))
        assertEquals(9.5, environment.doubleOr("MISSING", 9.5))
        assertEquals(10.5f, environment.floatOr("MISSING", 10.5f))
        assertFalse(environment.booleanOr("DEBUG", false))
        assertEquals(id, environment.uuidOr("MISSING", id))
        assertEquals(5.seconds, environment.durationOr("MISSING", 5.seconds))
        assertEquals(Mode.LOBBY, environment.enumOr("MISSING", Mode.LOBBY))
    }

    @Test
    fun `defaulted reads parse the present value instead of the default`() {
        assertEquals("text", environment.stringOr("STRING", default = "fallback"))
        assertEquals(42, environment.intOr("INT", 7))
        assertEquals(4_200_000_000L, environment.longOr("LONG", 8L))
        assertEquals(1.5, environment.doubleOr("DOUBLE", 9.5))
        assertEquals(2.5f, environment.floatOr("FLOAT", 10.5f))
        assertTrue(environment.booleanOr("BOOLEAN", false))
        assertEquals(id, environment.uuidOr("ID", UUID(0, 0)))
        assertEquals(30.seconds, environment.durationOr("DURATION", 5.seconds))
        assertEquals(Mode.SURVIVAL, environment.enumOr("ENUM", Mode.LOBBY))
    }

    @Test
    fun `a defaulted read rejects an unparsable value instead of using the default`() {
        val broken = EnvironmentVariables.from(mapOf("INT" to "many", "BOOLEAN" to "maybe"))

        assertFailsWith<InvalidEnvironmentVariableException> { broken.intOr("INT", 7) }
        assertFailsWith<InvalidEnvironmentVariableException> { broken.booleanOr("BOOLEAN", true) }
    }

    @Test
    fun `a defaulted read validates the default`() {
        assertFailsWith<EnvironmentVariableValidationException> {
            environment.intOr("MISSING", 0) { requireIn(1..65535) }
        }
        assertFailsWith<EnvironmentVariableValidationException> {
            environment.booleanOr("MISSING", false) { require { it } }
        }
    }

    @Test
    fun `delegates mirror the required, optional and defaulted reads`() {
        val delegates = PlainDelegates(environment)

        assertEquals("text", delegates.STRING)
        assertNull(delegates.OPTIONAL_STRING)
        assertEquals("fallback", delegates.STRING_OR)
        assertEquals(42, delegates.INT)
        assertNull(delegates.OPTIONAL_INT)
        assertEquals(7, delegates.INT_OR)
        assertEquals(4_200_000_000L, delegates.LONG)
        assertNull(delegates.OPTIONAL_LONG)
        assertEquals(8L, delegates.LONG_OR)
        assertEquals(1.5, delegates.DOUBLE)
        assertNull(delegates.OPTIONAL_DOUBLE)
        assertEquals(9.5, delegates.DOUBLE_OR)
        assertEquals(2.5f, delegates.FLOAT)
        assertNull(delegates.OPTIONAL_FLOAT)
        assertEquals(10.5f, delegates.FLOAT_OR)
        assertTrue(delegates.BOOLEAN)
        assertNull(delegates.OPTIONAL_BOOLEAN)
        assertFalse(delegates.BOOLEAN_OR)
        assertEquals(id, delegates.ID)
        assertNull(delegates.OPTIONAL_ID)
        assertEquals(UUID(0, 0), delegates.ID_OR)
        assertEquals(30.seconds, delegates.DURATION)
        assertNull(delegates.OPTIONAL_DURATION)
        assertEquals(5.seconds, delegates.DURATION_OR)
        assertEquals(Mode.SURVIVAL, delegates.ENUM)
        assertNull(delegates.OPTIONAL_ENUM)
        assertEquals(Mode.LOBBY, delegates.ENUM_OR)
    }

    @Test
    fun `required delegates throw when the variable is missing`() {
        val delegates = MissingDelegates(environment)

        assertFailsWith<MissingEnvironmentVariableException> { delegates.INT }
        assertFailsWith<MissingEnvironmentVariableException> { delegates.BOOLEAN }
        assertFailsWith<MissingEnvironmentVariableException> { delegates.ENUM }
    }

    @Test
    fun `sensitive typed reads hide an unparsable value`() {
        val broken = EnvironmentVariables.from(mapOf("SECRET" to SECRET))

        assertHidden { broken.required("SECRET", converter = String::toInt, sensitive = true) }
        assertHidden { broken.int("SECRET", sensitive = true) }
        assertHidden { broken.optionalInt("SECRET", sensitive = true) }
        assertHidden { broken.intOr("SECRET", 1, sensitive = true) }
        assertHidden { broken.long("SECRET", sensitive = true) }
        assertHidden { broken.optionalLong("SECRET", sensitive = true) }
        assertHidden { broken.longOr("SECRET", 1L, sensitive = true) }
        assertHidden { broken.double("SECRET", sensitive = true) }
        assertHidden { broken.optionalDouble("SECRET", sensitive = true) }
        assertHidden { broken.doubleOr("SECRET", 1.0, sensitive = true) }
        assertHidden { broken.float("SECRET", sensitive = true) }
        assertHidden { broken.optionalFloat("SECRET", sensitive = true) }
        assertHidden { broken.floatOr("SECRET", 1f, sensitive = true) }
        assertHidden { broken.uuid("SECRET", sensitive = true) }
        assertHidden { broken.optionalUuid("SECRET", sensitive = true) }
        assertHidden { broken.uuidOr("SECRET", id, sensitive = true) }
        assertHidden { broken.duration("SECRET", sensitive = true) }
        assertHidden { broken.optionalDuration("SECRET", sensitive = true) }
        assertHidden { broken.durationOr("SECRET", 1.seconds, sensitive = true) }
        assertHidden { broken.enum<Mode>("SECRET", sensitive = true) }
        assertHidden { broken.optionalEnum<Mode>("SECRET", sensitive = true) }
        assertHidden { broken.enumOr("SECRET", Mode.LOBBY, sensitive = true) }
    }

    @Test
    fun `sensitive typed reads hide a value that fails validation`() {
        val secrets = EnvironmentVariables.from(
            mapOf(
                "NUMBER" to "4242",
                "DECIMAL" to "4242.5",
                "ID" to SECRET_ID,
                "DURATION" to "4242s",
                "ENUM" to "SURVIVAL",
            ),
        )

        assertHidden("4242") { secrets.int("NUMBER", sensitive = true) { require(rejected) } }
        assertHidden("4242") {
            secrets.optionalInt("NUMBER", sensitive = true) { require(rejected) }
        }
        assertHidden("4242") { secrets.intOr("NUMBER", 1, sensitive = true) { require(rejected) } }
        assertHidden("4242") { secrets.long("NUMBER", sensitive = true) { require(rejected) } }
        assertHidden("4242") {
            secrets.optionalLong("NUMBER", sensitive = true) { require(rejected) }
        }
        assertHidden("4242") {
            secrets.longOr("NUMBER", 1L, sensitive = true) { require(rejected) }
        }
        assertHidden("4242") { secrets.double("DECIMAL", sensitive = true) { require(rejected) } }
        assertHidden("4242") {
            secrets.optionalDouble("DECIMAL", sensitive = true) { require(rejected) }
        }
        assertHidden("4242") {
            secrets.doubleOr("DECIMAL", 1.0, sensitive = true) { require(rejected) }
        }
        assertHidden("4242") { secrets.float("DECIMAL", sensitive = true) { require(rejected) } }
        assertHidden("4242") {
            secrets.optionalFloat("DECIMAL", sensitive = true) { require(rejected) }
        }
        assertHidden("4242") {
            secrets.floatOr("DECIMAL", 1f, sensitive = true) { require(rejected) }
        }
        assertHidden(SECRET_ID) { secrets.uuid("ID", sensitive = true) { require(rejected) } }
        assertHidden(SECRET_ID) {
            secrets.optionalUuid("ID", sensitive = true) { require(rejected) }
        }
        assertHidden(SECRET_ID) { secrets.uuidOr("ID", id, sensitive = true) { require(rejected) } }
        assertHidden("4242") {
            secrets.duration("DURATION", sensitive = true) { require(rejected) }
        }
        assertHidden("4242") {
            secrets.optionalDuration("DURATION", sensitive = true) { require(rejected) }
        }
        assertHidden("4242") {
            secrets.durationOr("DURATION", 1.seconds, sensitive = true) { require(rejected) }
        }
        assertHidden("SURVIVAL") {
            secrets.enum<Mode>("ENUM", sensitive = true) { require(rejected) }
        }
        assertHidden("SURVIVAL") {
            secrets.optionalEnum<Mode>("ENUM", sensitive = true) { require(rejected) }
        }
        assertHidden("SURVIVAL") {
            secrets.enumOr("ENUM", Mode.LOBBY, sensitive = true) { require(rejected) }
        }
    }

    @Test
    fun `a sensitive defaulted read hides the default when validation fails`() {
        assertHidden("4242") {
            environment.intOr("MISSING", 4242, sensitive = true) { require(rejected) }
        }
        assertHidden("secret-default") {
            environment.stringOr("MISSING", default = "secret-default", sensitive = true) {
                require(rejected)
            }
        }
    }

    @Test
    fun `sensitive delegates hide an unparsable value`() {
        val delegates = SensitiveDelegates(EnvironmentVariables.from(SensitiveDelegates.broken))

        assertHidden { delegates.INT }
        assertHidden { delegates.OPTIONAL_INT }
        assertHidden { delegates.INT_OR }
        assertHidden { delegates.LONG }
        assertHidden { delegates.OPTIONAL_LONG }
        assertHidden { delegates.LONG_OR }
        assertHidden { delegates.DOUBLE }
        assertHidden { delegates.OPTIONAL_DOUBLE }
        assertHidden { delegates.DOUBLE_OR }
        assertHidden { delegates.FLOAT }
        assertHidden { delegates.OPTIONAL_FLOAT }
        assertHidden { delegates.FLOAT_OR }
        assertHidden { delegates.ID }
        assertHidden { delegates.OPTIONAL_ID }
        assertHidden { delegates.ID_OR }
        assertHidden { delegates.DURATION }
        assertHidden { delegates.OPTIONAL_DURATION }
        assertHidden { delegates.DURATION_OR }
        assertHidden { delegates.ENUM }
        assertHidden { delegates.OPTIONAL_ENUM }
        assertHidden { delegates.ENUM_OR }
        assertHidden { delegates.STRING_OR }
    }

    @Test
    fun `a non-sensitive typed read keeps the value in the failure`() {
        val broken = EnvironmentVariables.from(mapOf("SECRET" to SECRET))

        val failure = assertFailsWith<InvalidEnvironmentVariableException> { broken.int("SECRET") }

        assertEquals(SECRET, failure.rawValue)
        assertContains(failure.message.orEmpty(), SECRET)
    }

    private val rejected: (Any?) -> Boolean = { false }

    private fun assertHidden(secret: String = SECRET, read: () -> Any?) {
        val failure = assertFailsWith<EnvironmentVariableException> { read() }

        assertFalse(secret in failure.message.orEmpty(), "message: ${failure.message}")
        assertFalse(secret in failure.toString(), "toString: $failure")
        assertFalse(secret in failure.stackTraceToString(), "stack trace carries the value")
        assertNull(failure.cause)
    }

    private class PlainDelegates(environment: EnvironmentVariables) {
        val STRING by environment.required()
        val OPTIONAL_STRING by environment.optional()
        val STRING_OR by environment.stringOr("fallback")
        val INT by environment.int()
        val OPTIONAL_INT by environment.optionalInt()
        val INT_OR by environment.intOr(7)
        val LONG by environment.long()
        val OPTIONAL_LONG by environment.optionalLong()
        val LONG_OR by environment.longOr(8L)
        val DOUBLE by environment.double()
        val OPTIONAL_DOUBLE by environment.optionalDouble()
        val DOUBLE_OR by environment.doubleOr(9.5)
        val FLOAT by environment.float()
        val OPTIONAL_FLOAT by environment.optionalFloat()
        val FLOAT_OR by environment.floatOr(10.5f)
        val BOOLEAN by environment.boolean()
        val OPTIONAL_BOOLEAN by environment.optionalBoolean()
        val BOOLEAN_OR by environment.booleanOr(false)
        val ID by environment.uuid()
        val OPTIONAL_ID by environment.optionalUuid()
        val ID_OR by environment.uuidOr(UUID(0, 0))
        val DURATION by environment.duration()
        val OPTIONAL_DURATION by environment.optionalDuration()
        val DURATION_OR by environment.durationOr(5.seconds)
        val ENUM by environment.enum<Mode>()
        val OPTIONAL_ENUM by environment.optionalEnum<Mode>()
        val ENUM_OR by environment.enumOr(Mode.LOBBY)
    }

    private class MissingDelegates(environment: EnvironmentVariables) {
        val INT by environment.int().named("MISSING")
        val BOOLEAN by environment.boolean().named("MISSING")
        val ENUM by environment.enum<Mode>().named("MISSING")
    }

    private class SensitiveDelegates(environment: EnvironmentVariables) {
        val INT by environment.int(sensitive = true)
        val OPTIONAL_INT by environment.optionalInt(sensitive = true)
        val INT_OR by environment.intOr(1, sensitive = true)
        val LONG by environment.long(sensitive = true)
        val OPTIONAL_LONG by environment.optionalLong(sensitive = true)
        val LONG_OR by environment.longOr(1L, sensitive = true)
        val DOUBLE by environment.double(sensitive = true)
        val OPTIONAL_DOUBLE by environment.optionalDouble(sensitive = true)
        val DOUBLE_OR by environment.doubleOr(1.0, sensitive = true)
        val FLOAT by environment.float(sensitive = true)
        val OPTIONAL_FLOAT by environment.optionalFloat(sensitive = true)
        val FLOAT_OR by environment.floatOr(1f, sensitive = true)
        val ID by environment.uuid(sensitive = true)
        val OPTIONAL_ID by environment.optionalUuid(sensitive = true)
        val ID_OR by environment.uuidOr(UUID(0, 0), sensitive = true)
        val DURATION by environment.duration(sensitive = true)
        val OPTIONAL_DURATION by environment.optionalDuration(sensitive = true)
        val DURATION_OR by environment.durationOr(1.seconds, sensitive = true)
        val ENUM by environment.enum<Mode>(sensitive = true)
        val OPTIONAL_ENUM by environment.optionalEnum<Mode>(sensitive = true)
        val ENUM_OR by environment.enumOr(Mode.LOBBY, sensitive = true)
        val STRING_OR by environment.stringOr("fallback", sensitive = true) {
            require("rejected") { false }
        }

        companion object {
            val broken: Map<String, String> = mapOf(
                "INT" to SECRET,
                "OPTIONAL_INT" to SECRET,
                "INT_OR" to SECRET,
                "LONG" to SECRET,
                "OPTIONAL_LONG" to SECRET,
                "LONG_OR" to SECRET,
                "DOUBLE" to SECRET,
                "OPTIONAL_DOUBLE" to SECRET,
                "DOUBLE_OR" to SECRET,
                "FLOAT" to SECRET,
                "OPTIONAL_FLOAT" to SECRET,
                "FLOAT_OR" to SECRET,
                "ID" to SECRET,
                "OPTIONAL_ID" to SECRET,
                "ID_OR" to SECRET,
                "DURATION" to SECRET,
                "OPTIONAL_DURATION" to SECRET,
                "DURATION_OR" to SECRET,
                "ENUM" to SECRET,
                "OPTIONAL_ENUM" to SECRET,
                "ENUM_OR" to SECRET,
                "STRING_OR" to SECRET,
            )
        }
    }

    private companion object {
        const val SECRET = "hunter2-s3cret"
        const val SECRET_ID = "9b2f0c7e-6d1a-4c55-8a3e-5d7c1f2b9e44"
    }
}
