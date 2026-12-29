package mextensionserver

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.encoder.PatternLayoutEncoder
import ch.qos.logback.classic.spi.Configurator
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.ConsoleAppender
import ch.qos.logback.core.spi.ContextAwareBase
import org.slf4j.Logger

/**
 * The first desktop log line precedes the HTTP listener. Configure our one
 * console appender without loading Logback's XML parser on every launch.
 * An operator's configuration still goes through Logback's normal loader.
 */
class DesktopLoggingConfigurator :
    ContextAwareBase(),
    Configurator {
    override fun configure(loggerContext: LoggerContext): Configurator.ExecutionStatus {
        val loader = javaClass.classLoader
        if (!System.getProperty("logback.configurationFile").isNullOrBlank() ||
            loader.getResource("logback-test.xml") != null ||
            loader.getResource("logback.xml") != null
        ) {
            return Configurator.ExecutionStatus.INVOKE_NEXT_IF_ANY
        }

        val layout =
            PatternLayoutEncoder().apply {
                context = loggerContext
                pattern = "%d{HH:mm:ss.SSS} [%thread] %highlight(%-5level) %logger - %msg%n"
                start()
            }
        val console =
            ConsoleAppender<ILoggingEvent>().apply {
                context = loggerContext
                name = "STDOUT"
                encoder = layout
                start()
            }
        loggerContext.getLogger("Exposed").level = Level.ERROR
        loggerContext.getLogger(Logger.ROOT_LOGGER_NAME).apply {
            level = Level.INFO
            addAppender(console)
        }
        return Configurator.ExecutionStatus.DO_NOT_INVOKE_NEXT_IF_ANY
    }
}
