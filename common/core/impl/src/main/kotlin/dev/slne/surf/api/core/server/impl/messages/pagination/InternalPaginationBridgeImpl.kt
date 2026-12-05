package dev.slne.surf.api.core.server.impl.messages.pagination

import dev.slne.surf.api.core.server.impl.messages.pagination.suspend.SuspendPaginationBuilderImpl
import dev.slne.surf.api.messages.pagination.InternalPaginationBridge
import dev.slne.surf.api.messages.pagination.PaginationBuilder
import dev.slne.surf.api.messages.pagination.SuspendPaginationBuilder
import dev.slne.surf.api.spring.context.COROUTINE_SCOPE_BEAN
import kotlinx.coroutines.CoroutineScope
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.stereotype.Service

@Service
class InternalPaginationBridgeImpl(
    @Qualifier(COROUTINE_SCOPE_BEAN) private val runtimeScope: CoroutineScope,
) : InternalPaginationBridge {
    override fun <T> createPaginationBuilder(): PaginationBuilder<T> {
        return PaginationBuilderImpl()
    }

    override fun <T> createPaginationBuilderSuspend(): SuspendPaginationBuilder<T> {
        return SuspendPaginationBuilderImpl(runtimeScope)
    }
}
