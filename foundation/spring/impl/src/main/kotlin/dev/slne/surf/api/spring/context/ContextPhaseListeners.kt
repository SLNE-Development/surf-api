package dev.slne.surf.api.spring.context

import org.apache.commons.logging.LogFactory
import org.springframework.beans.factory.getBeansOfType
import org.springframework.context.ApplicationContext

/**
 * Runs [ContextPhaseListener.afterEnable] of every listener defined in this context itself.
 */
internal suspend fun ApplicationContext.runAfterEnable() {
    for (listener in getBeansOfType<ContextPhaseListener>().values) {
        listener.afterEnable()
    }
}

/**
 * Runs [ContextPhaseListener.beforeDisable] of every listener defined in this context itself; a
 * failing listener is logged under [owner] and does not stop the others.
 */
internal suspend fun ApplicationContext.runBeforeDisable(owner: String) {
    getBeansOfType<ContextPhaseListener>().values.forEachLoggingFailures(
        logFailure = { listener, exception -> logBeforeDisableFailure(listener, owner, exception) },
    ) { it.beforeDisable() }
}

private fun logBeforeDisableFailure(
    listener: ContextPhaseListener,
    owner: String,
    exception: Throwable,
) {
    LogFactory.getLog(ContextPhaseListener::class.java)
        .error("beforeDisable of ${listener.javaClass.name} in '$owner' failed", exception)
}
