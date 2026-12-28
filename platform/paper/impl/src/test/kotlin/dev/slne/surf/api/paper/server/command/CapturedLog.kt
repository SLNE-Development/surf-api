package dev.slne.surf.api.paper.server.command

import org.apache.logging.log4j.Level
import org.apache.logging.log4j.core.LogEvent
import org.apache.logging.log4j.core.LoggerContext
import org.apache.logging.log4j.core.appender.AbstractAppender
import org.apache.logging.log4j.core.config.Property
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Captures what reaches Log4j's root logger, which SLF4J writes to on the test class path.
 */
internal object CapturedLog {

    /**
     * Runs [block] and returns the events of level warning and above logged while it ran.
     */
    fun during(block: () -> Unit): List<LogEvent> {
        val appender = RecordingAppender()
        appender.start()

        val context = LoggerContext.getContext(false)
        val rootLogger = context.configuration.rootLogger
        val level = rootLogger.level
        rootLogger.level = Level.WARN
        rootLogger.addAppender(appender, null, null)
        context.updateLoggers()

        try {
            block()
        } finally {
            rootLogger.removeAppender(appender.name)
            rootLogger.level = level
            context.updateLoggers()
            appender.stop()
        }

        return appender.events.toList()
    }

    private class RecordingAppender :
        AbstractAppender("captured-log", null, null, true, Property.EMPTY_ARRAY) {
        val events = CopyOnWriteArrayList<LogEvent>()

        override fun append(event: LogEvent) {
            events += event.toImmutable()
        }
    }
}
