package dev.slne.surf.api.spring.context

/**
 * Takes part in the enable and disable phases of a plugin or an application, around its own
 * lifecycle hooks.
 *
 * Beans of a plugin's full context that implement it are called by the plugin's context:
 * [afterEnable] once every `onEnable` hook of the plugin has run, [beforeDisable] before the first
 * `onDisable` hook runs. A root context that hosts an application, such as a standalone service or
 * a microservice, calls the listeners defined in it the same way. A surf-api module contributes
 * such a bean to start serving a plugin's endpoints only once the plugin is enabled, and to stop
 * accepting work while the plugin's beans are still alive.
 *
 * A failing [afterEnable] fails the enable phase. A failing [beforeDisable] is logged and does not
 * keep the other listeners or the disable hooks from running.
 */
interface ContextPhaseListener {

    /**
     * Runs after every `onEnable` hook.
     */
    suspend fun afterEnable() {}

    /**
     * Runs before the first `onDisable` hook.
     */
    suspend fun beforeDisable() {}
}
