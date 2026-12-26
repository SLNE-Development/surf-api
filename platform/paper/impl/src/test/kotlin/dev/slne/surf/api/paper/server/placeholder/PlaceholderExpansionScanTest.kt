package dev.slne.surf.api.paper.server.placeholder

import dev.slne.surf.api.paper.placeholder.PlaceholderExpansion
import dev.slne.surf.api.paper.server.placeholder.fixture.scanned.ScannedExpansion
import org.springframework.beans.factory.getBeansWithAnnotation
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import kotlin.test.Test
import kotlin.test.assertEquals

class PlaceholderExpansionScanTest {

    @Test
    fun `scanned expansion is a bean without any placeholder plugin`() {
        AnnotationConfigApplicationContext().use { context ->
            context.scan(ScannedExpansion::class.java.packageName)
            context.refresh()

            val types: List<Class<*>> = context.getBeansWithAnnotation<PlaceholderExpansion>()
                .values
                .map { it.javaClass }
            assertEquals(listOf(ScannedExpansion::class.java), types)
        }
    }
}
