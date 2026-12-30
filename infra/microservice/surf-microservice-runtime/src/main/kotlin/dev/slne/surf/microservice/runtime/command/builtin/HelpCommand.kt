package dev.slne.surf.microservice.runtime.command.builtin

import dev.slne.surf.api.command.CommandArgumentType
import dev.slne.surf.api.command.argument.word
import dev.slne.surf.api.command.fail
import dev.slne.surf.api.command.sendReply
import dev.slne.surf.api.command.suggests
import dev.slne.surf.microservice.api.command.MicroserviceCommand
import dev.slne.surf.microservice.api.command.MicroserviceCommandScope
import dev.slne.surf.microservice.api.command.MicroserviceCommandSender
import dev.slne.surf.microservice.runtime.command.CommandHelp
import dev.slne.surf.microservice.runtime.command.MicroserviceCommandRegistrar

/**
 * `help` lists the commands of [commands], one line each: `name (alias, …) - description`.
 * `help <command>` shows the lines that run one of them.
 */
internal class HelpCommand(
    private val commands: MicroserviceCommandRegistrar,
) : MicroserviceCommand("help") {
    override fun MicroserviceCommandScope.define() {
        description("Lists all commands, or shows the usage of one.")

        val label: CommandArgumentType<MicroserviceCommandSender, String> = word()
        val name = argument(
            "command",
            label.suggests { commands.help(sender).map { entry -> entry.name } }.optional(),
        )

        executes {
            val help = commands.help(sender)
            val named = name()

            if (named == null) {
                sendReply { info("Commands:") }
                for (entry in help) {
                    sendReply { info("  ${describe(entry, withAliases = true)}") }
                }
            } else {
                val entry = help.find { entry -> entry.isNamed(named) }
                    ?: fail { error("Unknown command '$named'.") }

                sendReply { info(describe(entry, withAliases = false)) }
                for (line in entry.usage) {
                    sendReply { info("  $line") }
                }
            }
        }
    }

    private fun CommandHelp.isNamed(label: String): Boolean {
        return name.equals(label, ignoreCase = true) ||
                aliases.any { alias -> alias.equals(label, ignoreCase = true) }
    }

    private fun describe(entry: CommandHelp, withAliases: Boolean): String {
        return buildString {
            append(entry.name)

            if (withAliases && entry.aliases.isNotEmpty()) {
                entry.aliases.joinTo(this, prefix = " (", postfix = ")")
            }

            if (entry.description != null) {
                append(" - ").append(entry.description)
            }
        }
    }
}
