package dev.slne.surf.api.command

import com.mojang.brigadier.builder.LiteralArgumentBuilder
import net.kyori.adventure.audience.Audience
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CommandDefinitionRulesTest {

    @Test
    fun `names and aliases are unique among siblings`() {
        assertProblem("Command '/x admin': 'admin' is declared twice") {
            argument("admin", word()) { executes {} }
            literal("admin") { executes {} }
        }
        assertProblem("Command '/x b': 'c' is declared twice") {
            literal("a", "c") { executes {} }
            literal("b", "c") { executes {} }
        }
        assertProblem("Command '/x a': 'a' is declared twice") {
            literal("a", "a") { executes {} }
        }

        val failure = assertFailsWith<CommandDefinitionException> {
            command<Audience>("x", "x") { executes {} }.definition
        }
        assertEquals("Command '/x': 'x' is declared twice", failure.message)
    }

    @Test
    fun `argument names are unique along a path`() {
        assertProblem("Command '/x <a> <a>': two arguments of the path have the same name") {
            argument("a", word())
            argument("a", integer())
            executes {}
        }
        assertProblem("Command '/x <a> b <a>': two arguments of the path have the same name") {
            argument("a", word()) {
                literal("b") {
                    argument("a", word()) { executes {} }
                }
            }
        }
    }

    @Test
    fun `nothing follows a greedy argument`() {
        val message = "nothing can follow the greedy argument <text>"

        assertProblem("Command '/x <text> <n>': $message") {
            argument("text", greedyString())
            argument("n", integer())
            executes {}
        }
        assertProblem("Command '/x <text> more': $message") {
            argument("text", greedyString()) {
                literal("more") { executes {} }
            }
        }
        assertProblem("Command '/x <text>': a raw node cannot follow the greedy argument <text>") {
            argument("text", greedyString()) {
                rawNode { LiteralArgumentBuilder.literal<Any>("raw").build() }
            }
        }
    }

    @Test
    fun `only arguments of the line and one executor follow an argument of the line`() {
        val rule = "must precede the argument or stand in its block"

        assertProblem("Command '/x <a>': literal '#list' $rule") {
            argument("a", word())
            literal("#list") { executes {} }
            executes {}
        }
        assertProblem("Command '/x <a>': argument <b> with a block $rule") {
            argument("a", integer())
            argument("b", word()) { executes {} }
        }
        assertProblem("Command '/x <a>': a raw node $rule") {
            argument("a", word())
            rawNode { LiteralArgumentBuilder.literal<Any>("raw").build() }
            executes {}
        }
    }

    @Test
    fun `no argument of the line follows the executor`() {
        fun CommandScope<Audience>.byHeight() {
            val height = argument("height", integer())
            executes { height() }
        }

        fun CommandScope<Audience>.byName() {
            val name = argument("name", word())
            executes { name() }
        }

        val rule = "must precede the executor or stand in the block of an argument"

        assertProblem("Command '/x <height>': argument <name> $rule") {
            byHeight()
            byName()
        }
        assertProblem("Command '/x': argument <a> $rule") {
            executes {}
            argument("a", word())
            executes {}
        }
    }

    @Test
    fun `no guard stands after an argument of the line`() {
        val rule = "must precede the argument or stand in its block"

        assertProblem("Command '/x <a>': permission $rule") {
            argument("a", word())
            permission("surf.x")
            executes {}
        }
        assertProblem("Command '/x <a>': requires $rule") {
            argument("a", word())
            requires { true }
            executes {}
        }
    }

    @Test
    fun `no guard stands in the block of an optional argument`() {
        val rule = "would not cover the command without the optional argument"

        assertProblem("Command '/x [a]': permission $rule") {
            argument("a", word().optional()) {
                permission("surf.x")
                executes {}
            }
        }
        assertProblem("Command '/x [a]': requires $rule") {
            argument("a", word().optional()) {
                requires { true }
                executes {}
            }
        }
    }

    @Test
    fun `only optional arguments follow an optional argument`() {
        val message = "only optional arguments can follow the optional argument <a>"

        assertProblem("Command '/x [a] <b>': $message") {
            argument("a", word().optional())
            argument("b", word())
            executes {}
        }
        assertProblem("Command '/x [a] b': $message") {
            argument("a", word().optional()) {
                literal("b") { executes {} }
            }
        }
        assertProblem("Command '/x [a]': a raw node cannot follow the optional argument <a>") {
            argument("a", word().optional()) {
                rawNode { LiteralArgumentBuilder.literal<Any>("raw").build() }
            }
        }
    }

    @Test
    fun `sibling arguments differ in what reads them`() {
        assertProblem("Command '/x <b>': cannot be told apart from <a> beside it") {
            argument("a", word()) { executes {} }
            argument("b", string()) { executes {} }
        }
        assertProblem("Command '/x <b>': cannot be told apart from <a> beside it") {
            argument("a", integer()) { executes {} }
            val b = argument("b", integer())
            executes { b() }
        }
    }

    @Test
    fun `every path has an executor`() {
        assertProblem("Command '/x': has no executor") {}
        assertProblem("Command '/x a': has no executor") { literal("a") {} }
        assertProblem("Command '/x [a]': has no executor") {
            executes {}
            argument("a", word().optional()) {}
        }
        assertProblem("Command '/x <a>': has no executor") { argument("a", word()) }
    }

    @Test
    fun `a path has one executor`() {
        val message = "has more than one executor"

        assertProblem("Command '/x': $message") {
            executes {}
            executes {}
        }
        assertProblem("Command '/x': $message") {
            executes {}
            argument("a", word().optional()) { executes {} }
        }
        assertProblem("Command '/x': $message") {
            argument("a", word().optional()) { executes {} }
            argument("b", integer().optional()) { executes {} }
        }
    }

    @Test
    fun `executesResult does not follow a suspending parser`() {
        val message = "executesResult cannot follow the suspending argument <a>"

        assertProblem("Command '/x <a> <b>': $message") {
            val a = argument("a", offlinePlayer())
            val b = argument("b", integer())
            executesResult { a().length + b() }
        }
        assertProblem("Command '/x <a> b': $message") {
            argument("a", offlinePlayer()) { a ->
                literal("b") { executesResult { a().length } }
            }
        }
    }

    @Test
    fun `executesResult does not follow an orElse default`() {
        val message = "executesResult cannot follow the suspending argument <a>"

        assertProblem("Command '/x [a]': $message") {
            val a = argument("a", integer().orElse { 1 })
            executesResult { a() }
        }
    }

    @Test
    fun `a choice holds only words`() {
        assertProblem("Command '/x <channel>': '#list' is not a word; declare it with literal") {
            val channel = argument("channel", choice("global", "#list"))
            executes { channel() }
        }
        assertProblem("Command '/x [channel]': '' is not a word; declare it with literal") {
            argument("channel", choice("").optional()) { executes {} }
        }
    }

    @Test
    fun `only the command itself has a description`() {
        assertProblem("Command '/x a': only the command itself has a description") {
            literal("a") {
                description("A")
                executes {}
            }
        }
    }

    private fun assertProblem(message: String, block: CommandScope<Audience>.() -> Unit) {
        val failure = assertFailsWith<CommandDefinitionException> {
            command("x", block = block).definition
        }

        assertEquals(message, failure.message)
    }
}
