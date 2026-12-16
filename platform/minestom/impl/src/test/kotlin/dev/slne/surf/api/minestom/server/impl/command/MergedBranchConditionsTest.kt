package dev.slne.surf.api.minestom.server.impl.command

import dev.slne.surf.api.minestom.command.CommandAPICommand
import dev.slne.surf.api.minestom.command.CommandTree
import dev.slne.surf.api.minestom.command.argument.LiteralArgument
import dev.slne.surf.api.minestom.command.argument.StringArgument
import dev.slne.surf.api.minestom.command.dsl.anyExecutor
import net.minestom.testing.Env
import net.minestom.testing.EnvTest
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger

@EnvTest
class MergedBranchConditionsTest {
    @Test
    fun `a sender with the permission of a merged branch runs that branch`(env: Env) {
        withPlayer(env, setOf("merged.admin")) { player ->
            val publicRuns = AtomicInteger()
            val adminRuns = AtomicInteger()
            registerMergedTree("merged-granted", publicRuns = publicRuns, adminRuns = adminRuns)

            assertTrue(runCommand(player, "merged-granted set other base"))
            assertTrue(runCommand(player, "merged-granted set base"))

            assertEquals(1, adminRuns.get())
            assertEquals(1, publicRuns.get())
        }
    }

    @Test
    fun `a sender without the permission of a merged branch runs only the public branch`(
        env: Env,
    ) {
        withPlayer(env) { player ->
            val publicRuns = AtomicInteger()
            val adminRuns = AtomicInteger()
            registerMergedTree("merged-denied", publicRuns = publicRuns, adminRuns = adminRuns)

            assertTrue(runCommand(player, "merged-denied set base"))
            assertFalse(runCommand(player, "merged-denied set other base"))

            assertEquals(1, publicRuns.get())
            assertEquals(0, adminRuns.get())
        }
    }

    @Test
    fun `a path executes before an optional argument the sender may not use`(env: Env) {
        withPlayer(env) { player ->
            val runs = AtomicInteger()
            CommandAPICommand("optional-guard")
                .withArguments(StringArgument("name"))
                .withOptionalArguments(StringArgument("owner").withPermission("optional.owner"))
                .anyExecutor { _, _ -> runs.incrementAndGet() }
                .register()

            assertTrue(runCommand(player, "optional-guard base"))
            assertFalse(runCommand(player, "optional-guard base other"))

            assertEquals(1, runs.get())
        }
    }

    private fun registerMergedTree(
        label: String,
        publicRuns: AtomicInteger,
        adminRuns: AtomicInteger,
    ) {
        CommandTree(label)
            .then(
                LiteralArgument("set").then(
                    StringArgument("name").anyExecutor { _, _ -> publicRuns.incrementAndGet() },
                ),
            )
            .then(
                LiteralArgument("set")
                    .withPermission("merged.admin")
                    .then(
                        StringArgument("owner").then(
                            StringArgument("name")
                                .anyExecutor { _, _ -> adminRuns.incrementAndGet() },
                        ),
                    ),
            )
            .register()
    }
}
