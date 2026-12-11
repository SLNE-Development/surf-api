package dev.slne.surf.api.config.environment

import kotlin.test.*

/**
 * Verifies that validation failures of sensitive environment variables never carry the value, and
 * that non-sensitive variables keep their detailed reason.
 */
class SensitiveValidationFailureTest {

    private val secret = "hunter2-s3cret"
    private val environment = EnvironmentVariables.from(mapOf("TOKEN" to secret))

    @Test
    fun `a throwing rule on a sensitive variable does not leak the rule message`() {
        val failure = assertFailsWith<EnvironmentVariableValidationException> {
            environment.required("TOKEN", sensitive = true) {
                require { error("rejected $secret") }
            }
        }

        assertNoSecret(failure)
    }

    @Test
    fun `a throwing validation block on a sensitive variable does not leak its message`() {
        val failure = assertFailsWith<EnvironmentVariableValidationException> {
            environment.required("TOKEN", sensitive = true) {
                throw IllegalArgumentException("rejected $secret")
            }
        }

        assertNoSecret(failure)
    }

    @Test
    fun `a throwing rule on a required secret does not leak the rule message`() {
        val failure = assertFailsWith<EnvironmentVariableValidationException> {
            environment.requiredSecret("TOKEN") { require { error("rejected $secret") } }
        }

        assertNoSecret(failure)
    }

    @Test
    fun `a throwing rule on a sensitive optional variable does not leak the rule message`() {
        val failure = assertFailsWith<EnvironmentVariableValidationException> {
            environment.optional("TOKEN", sensitive = true) {
                require { error("rejected $secret") }
            }
        }

        assertNoSecret(failure)
    }

    @Test
    fun `a throwing rule on a sensitive defaulted variable does not leak the default`() {
        val failure = assertFailsWith<EnvironmentVariableValidationException> {
            environment.stringOr("MISSING", default = secret, sensitive = true) {
                require { error("rejected $secret") }
            }
        }

        assertNoSecret(failure)
    }

    @Test
    fun `a throwing rule on a sensitive delegate does not leak the rule message`() {
        val delegate = environment.required(sensitive = true) {
            require { error("rejected $secret") }
        }
        val failure = assertFailsWith<EnvironmentVariableValidationException> {
            val token by delegate.named("TOKEN")
            token
        }

        assertNoSecret(failure)
    }

    @Test
    fun `a rejecting rule on a sensitive variable does not leak the value`() {
        val failure = assertFailsWith<EnvironmentVariableValidationException> {
            environment.required("TOKEN", sensitive = true) {
                require("expected a different value") { false }
            }
        }

        assertEquals("expected a different value", failure.reason)
        assertNoSecret(failure)
    }

    @Test
    fun `a throwing rule on a non-sensitive variable keeps the rule message as the reason`() {
        val failure = assertFailsWith<EnvironmentVariableValidationException> {
            environment.required("TOKEN") { require { error("rejected $secret") } }
        }

        assertEquals("rejected $secret", failure.reason)
        assertEquals(secret, failure.rawValue)
        assertContains(failure.message.orEmpty(), "rejected $secret")
        assertNotNull(failure.cause)
    }

    private fun assertNoSecret(failure: EnvironmentVariableValidationException) {
        assertFalse(secret in failure.reason, "reason: ${failure.reason}")
        assertFalse(secret in failure.message.orEmpty(), "message: ${failure.message}")
        assertFalse(secret in failure.toString(), "toString: $failure")
        assertFalse(secret in failure.stackTraceToString(), "stack trace carries the value")
        assertNull(failure.rawValue)
        assertNull(failure.cause)
    }
}
