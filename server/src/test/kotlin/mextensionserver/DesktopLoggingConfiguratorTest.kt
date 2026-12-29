package mextensionserver

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.spi.Configurator
import org.slf4j.Logger
import java.util.ServiceLoader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DesktopLoggingConfiguratorTest {
    @Test
    fun `service configures a single console and preserves log levels`() {
        val service = ServiceLoader.load(Configurator::class.java).filterIsInstance<DesktopLoggingConfigurator>().single()
        val context = LoggerContext()
        try {
            assertEquals(Configurator.ExecutionStatus.DO_NOT_INVOKE_NEXT_IF_ANY, service.configure(context))
            val root = context.getLogger(Logger.ROOT_LOGGER_NAME)
            assertEquals(Level.INFO, root.level)
            assertEquals(Level.ERROR, context.getLogger("Exposed").level)
            assertTrue(root.getAppender("STDOUT").isStarted)
            assertEquals(1, root.iteratorForAppenders().asSequence().count())
        } finally {
            context.stop()
        }
    }

    @Test
    fun `explicit logging configuration takes precedence`() {
        val key = "logback.configurationFile"
        val previous = System.setProperty(key, "operator.xml")
        val context = LoggerContext()
        try {
            val status = DesktopLoggingConfigurator().configure(context)
            assertEquals(Configurator.ExecutionStatus.INVOKE_NEXT_IF_ANY, status)
            assertEquals(
                0,
                context
                    .getLogger(Logger.ROOT_LOGGER_NAME)
                    .iteratorForAppenders()
                    .asSequence()
                    .count(),
            )
        } finally {
            context.stop()
            if (previous == null) System.clearProperty(key) else System.setProperty(key, previous)
        }
    }
}
