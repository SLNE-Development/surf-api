package dev.slne.probe.commands

import dev.slne.surf.api.command.*
import dev.slne.surf.api.command.argument.choice
import dev.slne.surf.api.command.argument.greedyString
import dev.slne.surf.api.command.argument.string
import dev.slne.surf.api.command.argument.word
import dev.slne.surf.api.spring.SurfLifecycle
import dev.slne.surf.microservice.api.command.MicroserviceCommand
import dev.slne.surf.microservice.api.command.MicroserviceCommandRegistry
import dev.slne.surf.microservice.api.command.command
import dev.slne.surf.microservice.runtime.runMicroservice
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean

/**
 * A microservice with commands of the DSL: a shared command as a bean, commands that a hook
 * registers and, by property, a command of a taken label and a replaced built-in.
 */
@SpringBootApplication
class CommandProbeApplication {

    @Bean
    fun sharedGreetCommand(): SharedGreetCommand = SharedGreetCommand()

    @Bean
    @ConditionalOnProperty("probe.duplicate")
    fun duplicateGreetCommand(): MicroserviceCommand = command("greet") { executes { } }

    @Bean
    @ConditionalOnProperty("probe.replace-help")
    fun replacedHelpCommand(): MicroserviceCommand {
        return command("help") {
            executes { sender.sendMessage(Component.text("the help of the service")) }
        }
    }

    @Bean
    fun hookCommands(registry: MicroserviceCommandRegistry): HookCommands = HookCommands(registry)
}

/**
 * An argument type that knows no platform.
 */
fun nickname(): CommandArgumentType<Audience, String> {
    return word()
        .map { name ->
            if (name == "nobody") fail { error("There is no player named nobody.") }
            name
        }
        .suggests { listOf("Alice", "Bob") }
}

/**
 * A command that knows no platform.
 */
class SharedGreetCommand : SurfCommand<Audience>("greet") {
    override fun CommandScope<Audience>.define() {
        description("Greets a player.")

        val name = argument("name", nickname())
        val message = argument("message", greedyString().default("hello"))

        executes { sender.sendMessage(Component.text("greet [${message()}] ${name()}")) }
    }
}

class HookCommands(private val registry: MicroserviceCommandRegistry) : SurfLifecycle {
    override suspend fun onEnable() {
        registry.register(
            command("quote") {
                val first = argument("first", string())
                val rest = argument("rest", greedyString())

                executes { sender.sendMessage(Component.text("quote [${first()}] [${rest()}]")) }
            },
        )
        registry.register(
            command("mood") {
                val mood = argument("mood", choice("happy", "calm"))

                executes { sender.sendMessage(Component.text("mood ${mood()}")) }
            },
        )
    }
}

fun main(args: Array<String>) {
    runMicroservice<CommandProbeApplication>(args)
}
