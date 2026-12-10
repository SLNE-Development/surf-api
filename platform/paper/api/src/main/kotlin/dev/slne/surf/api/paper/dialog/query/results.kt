package dev.slne.surf.api.paper.dialog.query

data class PageResult<T>(
    val items: List<T>,
    val page: Int,
    val totalPages: Int,
    val totalItems: Int? = null,
)
