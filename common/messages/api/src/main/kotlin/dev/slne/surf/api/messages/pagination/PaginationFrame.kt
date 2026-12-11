package dev.slne.surf.api.messages.pagination

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.text.Component

/**
 * Read-only snapshot of the page that a [PaginationRenderer] or [SuspendPaginationRenderer] hook
 * renders.
 *
 * The frame is created once per rendered page by surf-api, which passes the same values to every
 * hook of that render. The class is final and its constructor is internal API, so renderers read a
 * frame and never build one.
 *
 * The frame does not validate [page] against [pages]: `renderUnknownPage` receives the requested
 * page, and `renderEmpty` receives a frame with `pages = 0`.
 *
 * @property width configured width of the frame in characters
 * @property indent configured indentation of the title and of every row, in spaces
 * @property page the page being rendered, 1-based
 * @property pages the number of pages the content spans
 * @property title title of the pagination
 */
class PaginationFrame @InternalSurfApi constructor(
    val width: Int,
    val indent: Int,
    val page: Int,
    val pages: Int,
    val title: Component,
)
