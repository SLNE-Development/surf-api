package dev.slne.minestom.fixtures.dsl

import dev.slne.surf.api.minestom.command.MinestomCommand
import dev.slne.surf.api.minestom.command.MinestomCommandScope
import dev.slne.surf.api.minestom.plugin.SurfMinestomPlugin
import org.springframework.stereotype.Component
import java.util.concurrent.atomic.AtomicInteger

/**
 * A plugin with a command bean of the command DSL.
 */
class DslPlugin : SurfMinestomPlugin() {
    companion object {
        const val COMMAND = "dslfixture"

        val runs = AtomicInteger()
    }
}

@Component
class DslFixtureCommand : MinestomCommand(DslPlugin.COMMAND) {
    override fun MinestomCommandScope.define() {
        executes { DslPlugin.runs.incrementAndGet() }
    }
}
