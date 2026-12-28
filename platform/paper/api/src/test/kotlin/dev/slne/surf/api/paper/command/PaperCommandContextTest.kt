package dev.slne.surf.api.paper.command

import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.exceptions.CommandSyntaxException
import io.mockk.every
import io.mockk.mockk
import io.papermc.paper.command.brigadier.CommandSourceStack
import net.kyori.adventure.text.ComponentLike
import net.kyori.adventure.text.TranslatableComponent
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import kotlin.test.*

class PaperCommandContextTest {

    @Test
    fun `a player executor is both the player and the entity`() {
        val player = mockk<Player>()
        val context = contextRunningAs(player)

        assertSame(player, context.playerOrThrow())
        assertSame(player, context.entityOrThrow())
    }

    @Test
    fun `an entity executor is no player`() {
        val entity = mockk<Entity>()
        val context = contextRunningAs(entity)

        assertNull(context.playerOrNull())
        assertSame(entity, context.entityOrThrow())
        assertEquals(
            "permissions.requires.player",
            translationKeyOf(assertFailsWith<CommandSyntaxException> { context.playerOrThrow() }),
        )
    }

    @Test
    fun `without an executor both accessors fail like Minecraft`() {
        val context = contextRunningAs(null)

        assertNull(context.playerOrNull())
        assertNull(context.entityOrNull())
        assertEquals(
            "permissions.requires.player",
            translationKeyOf(assertFailsWith<CommandSyntaxException> { context.playerOrThrow() }),
        )
        assertEquals(
            "permissions.requires.entity",
            translationKeyOf(assertFailsWith<CommandSyntaxException> { context.entityOrThrow() }),
        )
    }

    private fun contextRunningAs(entity: Entity?): PaperCommandContext {
        val stack = mockk<CommandSourceStack> { every { executor } returns entity }
        val brigadierContext = mockk<CommandContext<CommandSourceStack>> {
            every { source } returns stack
        }

        return mockk { every { brigadier } returns brigadierContext }
    }

    private fun translationKeyOf(failure: CommandSyntaxException): String {
        val message = assertIs<ComponentLike>(failure.rawMessage)

        return assertIs<TranslatableComponent>(message.asComponent()).key()
    }
}
