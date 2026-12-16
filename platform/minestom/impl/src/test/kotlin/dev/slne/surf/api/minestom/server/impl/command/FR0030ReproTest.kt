package dev.slne.surf.api.minestom.server.impl.command

import dev.slne.surf.api.minestom.command.CommandTree
import dev.slne.surf.api.minestom.command.argument.LiteralArgument
import dev.slne.surf.api.minestom.command.argument.StringArgument
import dev.slne.surf.api.minestom.command.dsl.anyExecutor
import net.minestom.testing.Env
import net.minestom.testing.EnvTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * FR-0030: two sibling branches whose first node shares name and kind merge in Brigadier, and the
 * later branch's argument-level permission is dropped without the executor re-check noticing.
 */
@EnvTest
class FR0030ReproTest {
    @Test
    fun `a guarded sibling branch is not executable for a sender without its permission`(env: Env) {
        withPlayer(env) { player ->
            val adminRuns = AtomicInteger()
            CommandTree("guard-second")
                .then(LiteralArgument("set").anyExecutor { _, _ -> })
                .then(
                    LiteralArgument("set")
                        .withPermission("guard.admin")
                        .then(
                            StringArgument("x").anyExecutor { _, _ -> adminRuns.incrementAndGet() },
                        ),
                )
                .register()

            runCommand(player, "guard-second set foo")

            assertEquals(
                0,
                adminRuns.get(),
                "the executor behind 'set'(guard.admin) ran for a sender without guard.admin",
            )
        }
    }

    @Test
    fun `an unguarded sibling branch stays executable when the guarded one is declared first`(
        env: Env,
    ) {
        withPlayer(env) { player ->
            val publicRuns = AtomicInteger()
            CommandTree("guard-first")
                .then(
                    LiteralArgument("set")
                        .withPermission("guard.admin")
                        .then(StringArgument("x").anyExecutor { _, _ -> }),
                )
                .then(LiteralArgument("set").anyExecutor { _, _ -> publicRuns.incrementAndGet() })
                .register()

            runCommand(player, "guard-first set")

            assertEquals(
                1,
                publicRuns.get(),
                "the unguarded 'set' branch was denied by the guard.admin requirement of its " +
                    "same-named sibling",
            )
        }
    }
}
