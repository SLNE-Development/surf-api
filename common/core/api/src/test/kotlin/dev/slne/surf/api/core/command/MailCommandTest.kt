package dev.slne.surf.api.core.command

import dev.slne.surf.api.command.argument.boolean
import dev.slne.surf.api.command.argument.string
import dev.slne.surf.api.command.command
import java.util.*
import kotlin.test.Test
import kotlin.test.assertEquals

private object PermissionRegistry {
    const val MAIL = "surf.mail"
}

private fun showMailbox(target: UUID) = Unit

private fun deliver(target: UUID, message: String) = Unit

/**
 * The `/mail` example of the command DSL, with stand-ins for its domain code.
 */
private val mail = command("mail") {
    permission(PermissionRegistry.MAIL)

    argument("target", offlinePlayer()) { target ->
        literal("info") {
            executes { showMailbox(target()) }
        }

        literal("send") {
            val message = argument("message", string())
            val silent = argument("silent", boolean().default(false))

            executes {
                if (silent()) sender.clearTitle()
                deliver(target(), message())
            }
        }
    }
}

class MailCommandTest {

    @Test
    fun `the mail example declares its two lines`() {
        val target = mail.definition.root.children.single()

        assertEquals("target", target.argument?.handle?.name)
        assertEquals(listOf("info", "send"), target.children.map { child -> child.names.single() })
    }
}
