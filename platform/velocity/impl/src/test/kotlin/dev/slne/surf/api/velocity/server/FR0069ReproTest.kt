package dev.slne.surf.api.velocity.server

import com.velocitypowered.api.event.Subscribe
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent
import org.junit.jupiter.api.Test
import kotlin.test.assertTrue

/**
 * FR-0069: [VelocityMain] enables every surf plugin from a `ProxyInitializeEvent` handler that
 * Velocity runs before LuckPerms' own enable handler, so a plugin's `onEnable` cannot use
 * LuckPerms.
 *
 * LuckPerms' `LPVelocityBootstrap.onEnable` is a `@Subscribe(order = FIRST)` handler of
 * `ProxyInitializeEvent` and registers the LuckPerms API there. Velocity runs handlers in
 * descending order of their priority, and `PostOrder.FIRST` is priority `Short.MAX_VALUE - 1`
 * (`VelocityEventManager.POST_ORDER_MAP`).
 */
class FR0069ReproTest {

    @Test
    fun `surf-api enables its plugins after LuckPerms handled ProxyInitializeEvent`() {
        val luckPermsPriority = FIRST_PRIORITY
        val surfPriority = surfEnablePriority()

        assertTrue(
            surfPriority < luckPermsPriority,
            "surf-api enables the surf plugins at priority $surfPriority, which Velocity runs " +
                "before LuckPerms' enable handler at priority $luckPermsPriority",
        )
    }

    private fun surfEnablePriority(): Short {
        val handler = VelocityMain::class.java.declaredMethods
            .single { method ->
                method.getAnnotation(Subscribe::class.java) != null &&
                    method.parameterTypes.firstOrNull() == ProxyInitializeEvent::class.java
            }

        return handler.getAnnotation(Subscribe::class.java).priority
    }

    private companion object {
        val FIRST_PRIORITY: Short = (Short.MAX_VALUE - 1).toShort()
    }
}
