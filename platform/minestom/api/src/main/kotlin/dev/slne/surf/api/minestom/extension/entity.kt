package dev.slne.surf.api.minestom.extension

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.Component.text
import net.minestom.server.component.DataComponents
import net.minestom.server.entity.Entity
import net.minestom.server.entity.metadata.EntityMeta

/**
 * The custom name of the entity, or its entity type name when it has none.
 */
val Entity.nameComponent: Component
    get() = get(DataComponents.CUSTOM_NAME) ?: text(this.entityType.key().asMinimalString())

inline fun <reified M : EntityMeta> Entity.editEntityMeta(noinline editor: (M) -> Unit) {
    editEntityMeta(M::class.java, editor)
}