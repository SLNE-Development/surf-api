package dev.slne.surf.api.messages.pagination

import net.kyori.adventure.text.Component

fun interface PaginationRowRenderer<T> {
    fun renderRow(value: T, index: Int): Collection<Component>

    fun interface Simple<T> : PaginationRowRenderer<T> {
        fun render(value: T): Component
        override fun renderRow(value: T, index: Int): Collection<Component> = listOf(render(value))
    }
}

fun interface SuspendPaginationRowRenderer<T> {
    suspend fun renderRow(value: T, index: Int): Collection<Component>

    fun interface Simple<T> : SuspendPaginationRowRenderer<T> {
        suspend fun render(value: T): Component
        override suspend fun renderRow(value: T, index: Int): Collection<Component> {
            return listOf(render(value))
        }
    }
}
