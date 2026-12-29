package commandbeans

import dev.slne.surf.api.spring.SurfLifecycle
import dev.slne.surf.api.velocity.command.VelocityCommand
import dev.slne.surf.api.velocity.command.VelocityCommandScope
import dev.slne.surf.api.velocity.plugin.SurfVelocityPlugin
import org.springframework.stereotype.Component

/**
 * A plugin main class outside `dev.slne.surf.api` with one command bean.
 */
class CommandBeanPlugin : SurfVelocityPlugin() {
    companion object {
        @Volatile
        var failEnable = false
    }
}

@Component
class PingCommand : VelocityCommand("ping") {
    override fun VelocityCommandScope.define() {
        executes { }
    }
}

@Component
class CommandBeanHooks : SurfLifecycle {

    override suspend fun onEnable() {
        check(!CommandBeanPlugin.failEnable) { "enable fails on purpose" }
    }
}
