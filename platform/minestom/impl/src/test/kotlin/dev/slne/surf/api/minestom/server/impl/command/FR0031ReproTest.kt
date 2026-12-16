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
 * FR-0031: argument-level permissions and requirements are lost when sibling branches with the
 * same node name merge; `ArgumentTreeNode.permissions` stays empty, so the executor re-check
 * never sees them.
 */
@EnvTest
class FR0031ReproTest {
    @Test
    fun `an admin branch behind a merged literal does not run without its permission`(env: Env) {
        withPlayer(env) { player ->
            val publicRuns = AtomicInteger()
            val adminRuns = AtomicInteger()
            CommandTree("home-permission")
                .then(
                    LiteralArgument("set")
                        .then(
                            StringArgument("name")
                                .anyExecutor { _, _ -> publicRuns.incrementAndGet() },
                        ),
                )
                .then(
                    LiteralArgument("set")
                        .withPermission("home.admin")
                        .then(
                            StringArgument("owner").then(
                                StringArgument("name")
                                    .anyExecutor { _, _ -> adminRuns.incrementAndGet() },
                            ),
                        ),
                )
                .register()

            runCommand(player, "home-permission set other base")

            assertEquals(
                0,
                adminRuns.get(),
                "the home.admin executor ran for a sender without home.admin",
            )
        }
    }

    @Test
    fun `an admin branch behind a merged literal does not run when its requirement fails`(
        env: Env,
    ) {
        withPlayer(env) { player ->
            val adminRuns = AtomicInteger()
            CommandTree("home-requirement")
                .then(
                    LiteralArgument("set").then(StringArgument("name").anyExecutor { _, _ -> }),
                )
                .then(
                    LiteralArgument("set")
                        .withRequirement { false }
                        .then(
                            StringArgument("owner").then(
                                StringArgument("name")
                                    .anyExecutor { _, _ -> adminRuns.incrementAndGet() },
                            ),
                        ),
                )
                .register()

            runCommand(player, "home-requirement set other base")

            assertEquals(
                0,
                adminRuns.get(),
                "the executor behind a failing requirement ran for the sender",
            )
        }
    }

    @Test
    fun `the public branch stays reachable when the admin branch is declared first`(env: Env) {
        withPlayer(env) { player ->
            val publicRuns = AtomicInteger()
            CommandTree("home-reversed")
                .then(
                    LiteralArgument("set")
                        .withPermission("home.admin")
                        .then(
                            StringArgument("owner").then(
                                StringArgument("name").anyExecutor { _, _ -> },
                            ),
                        ),
                )
                .then(
                    LiteralArgument("set")
                        .then(
                            StringArgument("name")
                                .anyExecutor { _, _ -> publicRuns.incrementAndGet() },
                        ),
                )
                .register()

            runCommand(player, "home-reversed set base")

            assertEquals(
                1,
                publicRuns.get(),
                "the public 'set' branch inherited the permission of its same-named sibling",
            )
        }
    }
}
