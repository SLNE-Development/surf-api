package dev.slne.surf.api.minestom.extension

import net.kyori.adventure.text.Component
import net.minestom.server.component.DataComponents
import net.minestom.server.entity.Entity
import net.minestom.server.entity.EntityType
import net.minestom.testing.EnvTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

@EnvTest
class EntityNameComponentTest {

    @Test
    fun `nameComponent is the custom name when the entity has one`() {
        val entity = Entity(EntityType.COW)
        entity.set(DataComponents.CUSTOM_NAME, Component.text("Bessie"))

        assertEquals(Component.text("Bessie"), entity.nameComponent)
    }

    @Test
    fun `nameComponent falls back to the entity type name`() {
        val entity = Entity(EntityType.COW)

        assertEquals(Component.text("cow"), entity.nameComponent)
    }
}
