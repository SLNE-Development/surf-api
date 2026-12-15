package dev.slne.surf.microservice.runtime.boot

import dev.slne.surf.microservice.api.MicroserviceInfo
import dev.slne.surf.microservice.runtime.health.MicroserviceHealth
import org.springframework.beans.factory.getBeansOfType
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.context.support.registerBean
import kotlin.io.path.Path
import kotlin.test.Test
import kotlin.test.assertTrue

class MicroserviceAutoConfigurationTest {

    @Test
    fun `backs off for a microservice info bean without the runtime`() {
        AnnotationConfigApplicationContext().use { context ->
            context.registerBean { MicroserviceInfo("punish", Path("unused")) }
            context.register(MicroserviceAutoConfiguration::class.java)
            context.refresh()

            assertTrue(context.getBeansOfType<MicroserviceAutoConfiguration>().isEmpty())
            assertTrue(context.getBeansOfType<MicroserviceHealth>().isEmpty())
        }
    }
}
