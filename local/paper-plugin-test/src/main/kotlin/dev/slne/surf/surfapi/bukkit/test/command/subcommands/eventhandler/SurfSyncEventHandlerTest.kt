package dev.slne.surf.surfapi.bukkit.test.command.subcommands.eventhandler

import dev.jorel.commandapi.CommandAPICommand
import dev.jorel.commandapi.kotlindsl.anyExecutor
import dev.jorel.commandapi.kotlindsl.playerExecutor
import dev.jorel.commandapi.kotlindsl.subcommand
import dev.slne.surf.api.messages.adventure.sendText
import dev.slne.surf.surfapi.bukkit.test.command.subcommands.eventhandler.event.TestSyncEvent
import dev.slne.surf.surfapi.bukkit.test.command.subcommands.eventhandler.listener.TestSyncEventListener

class SurfSyncEventHandlerTest(name: String) : CommandAPICommand(name) {
    init {

        subcommand("register") {
            anyExecutor { sender, _ ->
                TestSyncEventListener.register()
                sender.sendText {
                    appendInfoPrefix()
                    info("Registered TestSyncEvent listener")
                }
            }
        }

        subcommand("unregister") {
            anyExecutor { sender, _ ->
                TestSyncEventListener.unregister()
                sender.sendText {
                    appendInfoPrefix()
                    info("Unregistered TestSyncEvent listener")
                }
            }
        }

        subcommand("dispatch") {
            playerExecutor { sender, _ ->
                val playerUuid = sender.uniqueId
                val event = TestSyncEvent(playerUuid, "Test message from sync event handler")
                event.call()
                sender.sendText {
                    appendInfoPrefix()
                    info("Dispatched TestSyncEvent for ${sender.name}")
                }
            }
        }

        subcommand("status") {
            anyExecutor { sender, _ ->
                val lastEvent = TestSyncEventListener.getLastEvent()

                if (lastEvent != null) {
                    sender.sendText {
                        appendInfoPrefix()
                        info(
                            "Last event: Player UUID=${lastEvent.playerUuid}, " +
                                "message='${lastEvent.message}'",
                        )
                    }
                } else {
                    sender.sendText {
                        appendWarningPrefix()
                        warning("No event received yet")
                    }
                }
            }
        }

        subcommand("clear") {
            anyExecutor { sender, _ ->
                TestSyncEventListener.clearLastEvent()
                sender.sendText {
                    appendInfoPrefix()
                    info("Cleared last event")
                }
            }
        }
    }
}