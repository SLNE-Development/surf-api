package dev.slne.minestom.fixtures.failingdsl

import dev.slne.surf.api.minestom.command.MinestomCommand
import dev.slne.surf.api.minestom.command.MinestomCommandScope
import dev.slne.surf.api.minestom.plugin.SurfMinestomPlugin
import dev.slne.surf.api.spring.SurfLifecycle
import org.springframework.stereotype.Component
import java.util.concurrent.atomic.AtomicInteger

/**
 * A plugin with a command bean of the command DSL whose `onEnable` hook throws.
 */
class FailingDslPlugin : SurfMinestomPlugin() {
    companion object {
        const val COMMAND = "failingfixture"

        val runs = AtomicInteger()
    }
}

@Component
class FailingDslFixtureCommand : MinestomCommand(FailingDslPlugin.COMMAND) {
    override fun MinestomCommandScope.define() {
        executes { FailingDslPlugin.runs.incrementAndGet() }
    }
}

@Component
class FailingDslLifecycle : SurfLifecycle {
    override suspend fun onEnable() {
        error("onEnable fails on purpose")
    }
}
