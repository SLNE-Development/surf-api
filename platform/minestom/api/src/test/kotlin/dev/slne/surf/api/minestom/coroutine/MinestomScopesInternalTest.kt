package dev.slne.surf.api.minestom.coroutine

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import kotlin.test.assertTrue

/**
 * The global Minestom scopes belong to no plugin and are never cancelled, so plugins must not
 * reach them: a plugin starts its work in its injected `CoroutineScope`.
 */
class MinestomScopesInternalTest {

    @Test
    fun `the global scopes are internal api`() {
        val exposed = SCOPE_PROPERTIES.filterNot { property -> isInternalSurfApi(property) }

        assertTrue(exposed.isEmpty(), "Global scopes open to plugins: $exposed")
    }

    private fun isInternalSurfApi(property: String): Boolean {
        val message = "No synthetic get<Name>\$annotations method for $property: " +
            "the test relies on the Kotlin compiler emitting a property's annotations there"
        val annotations = assertDoesNotThrow(message) {
            Class.forName("dev.slne.surf.api.minestom.coroutine.MinestomScopeProviderKt")
                .getDeclaredMethod("get${property.replaceFirstChar(Char::uppercase)}\$annotations")
        }

        return annotations.isAnnotationPresent(InternalSurfApi::class.java)
    }

    private companion object {
        val SCOPE_PROPERTIES = listOf(
            "minestomScope",
            "minestomAsyncScope",
            "minestomBlockingScope",
        )
    }
}
