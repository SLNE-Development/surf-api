package dev.slne.surf.api.command.contract

import dev.slne.surf.api.command.argument.boolean
import dev.slne.surf.api.command.argument.integer
import dev.slne.surf.api.command.command
import dev.slne.surf.api.command.requiresPermission

private val permissionGuards = CommandContractCase(
    "a permission guards a command, a literal and an argument type",
    setOf(CommandContractFeature.PERMISSIONS),
) {
    val recorder = Recorder()
    started(
        command("contract-admin") {
            permission("contract.admin")
            executes { recorder.record("admin") }
        },
        command("contract-warp") {
            literal("set") {
                permission("contract.set")
                executes { recorder.record("set") }
            }
            literal("list") { executes { recorder.record("list") } }
        },
        command("contract-fly") {
            val silent = argument(
                "silent",
                boolean().requiresPermission("contract.silent").default(false),
            )

            executes { recorder.record("silent ${silent()}") }
        },
    )
    val player = newSender()
    val admin = newSender("contract.admin", "contract.set", "contract.silent")

    expectUnavailable(player, recorder, "contract-admin")
    expectRefused(player, recorder, "contract-warp set")
    expectRefused(player, recorder, "contract-fly true")
    expectValue(player, recorder, "contract-warp list", "list")
    expectValue(player, recorder, "contract-fly", "silent false")

    expectValue(admin, recorder, "contract-admin", "admin")
    expectValue(admin, recorder, "contract-warp set", "set")
    expectValue(admin, recorder, "contract-fly true", "silent true")
}

private val permissionHidesSuggestions = CommandContractCase(
    "a refused command, literal and argument type are not suggested",
    setOf(CommandContractFeature.PERMISSIONS, CommandContractFeature.SUGGESTIONS),
) {
    started(
        command("contract-vault") {
            permission("contract.vault")
            executes { }
        },
        command("contract-door") {
            literal("seal") {
                permission("contract.seal")
                executes { }
            }
            literal("open") { executes { } }
        },
        command("contract-light") {
            argument("dimmed", boolean().requiresPermission("contract.dim").default(false))

            executes { }
        },
    )
    val player = newSender()
    val admin = newSender("contract.vault", "contract.seal", "contract.dim")

    expectEquals(emptyList(), completions(player, "contract-vau"), "a refused command")
    expectEquals(emptyList(), completions(player, "contract-door s"), "a refused literal")
    expectEquals(emptyList(), completions(player, "contract-light "), "a refused argument")

    expectEquals(
        listOf("contract-vault"),
        completions(admin, "contract-vau"),
        "the command of a sender with its permission",
    )
    expectEquals(
        listOf("contract-door seal"),
        completions(admin, "contract-door s"),
        "the literal of a sender with its permission",
    )
    expectEquals(
        listOf("contract-light false", "contract-light true"),
        completions(admin, "contract-light "),
        "the argument of a sender with its permission",
    )
}

private val permissionCoversSubcommands = CommandContractCase(
    "a permission on a block covers all of its subcommands",
    setOf(CommandContractFeature.PERMISSIONS),
) {
    val recorder = Recorder()
    started(
        command("contract-region") {
            permission("contract.region")

            literal("claim") { executes { recorder.record("claim") } }
            literal("drop") {
                val id = argument("id", integer())

                executes { recorder.record("drop ${id()}") }
            }
        },
    )
    val player = newSender()
    val owner = newSender("contract.region")

    expectUnavailable(player, recorder, "contract-region claim")
    expectUnavailable(player, recorder, "contract-region drop 1")

    expectValue(owner, recorder, "contract-region claim", "claim")
    expectValue(owner, recorder, "contract-region drop 1", "drop 1")
}

private val permissionClientTree = CommandContractCase(
    "a client is shown only what its sender has the permission to use",
    setOf(CommandContractFeature.PERMISSIONS, CommandContractFeature.CLIENT_TREE),
) {
    started(
        command("contract-kit") {
            literal("give") {
                permission("contract.give")
                executes { }
            }
            literal("view") { executes { } }
            argument("amount", integer().requiresPermission("contract.amount")) { executes { } }
        },
        command("contract-secret") {
            permission("contract.secret")
            executes { }
        },
    )
    val player = newSender()
    val admin = newSender("contract.give", "contract.amount", "contract.secret")

    expectEquals(
        setOf("contract-kit", "contract-kit view"),
        player.clientTree("contract-kit").toSet(),
        "the tree of a sender without permissions",
    )
    expectEquals(emptyList(), player.clientTree("contract-secret"), "a refused command")
    expectEquals(
        setOf("contract-kit", "contract-kit give", "contract-kit view", "contract-kit <amount>"),
        admin.clientTree("contract-kit").toSet(),
        "the tree of a sender with every permission",
    )
    expectEquals(
        listOf("contract-secret"),
        admin.clientTree("contract-secret"),
        "the command of a sender with its permission",
    )
}

private val permissionAsked = CommandContractCase(
    "an executor asks whether its sender has a permission",
    setOf(CommandContractFeature.PERMISSIONS),
) {
    val recorder = Recorder()
    started(
        command("contract-rank") {
            executes { recorder.record(hasPermission("contract.vip")) }
        },
    )

    expectValue(newSender(), recorder, "contract-rank", false)
    expectValue(newSender("contract.vip"), recorder, "contract-rank", true)
}

internal val permissionCases: List<CommandContractCase> = listOf(
    permissionGuards,
    permissionHidesSuggestions,
    permissionCoversSubcommands,
    permissionClientTree,
    permissionAsked,
)
