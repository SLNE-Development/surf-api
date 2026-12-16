package dev.slne.surf.api.minestom.server.impl.command.brigadier

import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.minestom.command.CommandTree
import dev.slne.surf.api.minestom.command.argument.StringArgument
import dev.slne.surf.api.minestom.command.dsl.anyExecutor
import net.minestom.server.command.CommandSender
import net.minestom.testing.Env
import net.minestom.testing.EnvTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * FR-0036: two sibling branches whose first node shares name and kind merge in Brigadier, which
 * keeps only the first node's requirement, so a later branch's argument-level requirement is
 * bypassed and an earlier one over-restricts the unguarded sibling.
 */
@EnvTest
class FR0036ReproTest {
    @Test
    fun `a guarded sibling branch is not executable when its requirement fails`(env: Env) {
        val guardedRuns = AtomicInteger()
        val tree = treeOf(
            CommandTree("merge")
                .then(StringArgument("v").anyExecutor { _, _ -> })
                .then(
                    StringArgument("v")
                        .withRequirement { false }
                        .then(
                            StringArgument("w").anyExecutor { _, _ ->
                                guardedRuns.incrementAndGet()
                            },
                        ),
                ),
        )

        dispatchOrRefuse(tree, env, "merge a b")

        assertEquals(
            0,
            guardedRuns.get(),
            "the executor behind the argument whose requirement is always false ran",
        )
    }

    @Test
    fun `an unguarded sibling branch stays executable when the guarded one is declared first`(
        env: Env,
    ) {
        val publicRuns = AtomicInteger()
        val tree = treeOf(
            CommandTree("merge")
                .then(
                    StringArgument("v")
                        .withRequirement { false }
                        .then(StringArgument("w").anyExecutor { _, _ -> }),
                )
                .then(StringArgument("v").anyExecutor { _, _ -> publicRuns.incrementAndGet() }),
        )

        dispatchOrRefuse(tree, env, "merge a")

        assertEquals(
            1,
            publicRuns.get(),
            "the unguarded 'v' branch was refused by the failing requirement of its same-named " +
                "sibling",
        )
    }

    private fun treeOf(command: CommandTree): BrigadierCommandTree {
        return BrigadierCommandTree().apply {
            register(command.name, listOf(command.name), command.toDefinition())
        }
    }

    private fun dispatchOrRefuse(tree: BrigadierCommandTree, env: Env, input: String) {
        val sender: CommandSender = env.process().command().consoleSender

        try {
            tree.dispatcher.execute(input, sender)
        } catch (_: CommandSyntaxException) {
            // A refused command is the expected outcome of the contract.
        }
    }
}
