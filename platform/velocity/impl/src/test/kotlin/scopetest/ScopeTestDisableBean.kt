package scopetest

import dev.slne.surf.api.spring.SurfLifecycle
import kotlinx.coroutines.CompletableDeferred
import org.springframework.stereotype.Service

/**
 * Holds the disable hook of [ScopeTestPlugin] while a test has armed [ScopeTestDisableGate].
 */
@Service
class ScopeTestDisableBean : SurfLifecycle {

    override suspend fun onDisable() {
        val gate = ScopeTestDisableGate.armed ?: return

        gate.entered.complete(Unit)
        gate.released.await()
    }
}

/**
 * Lets a test observe and release the disable hook of [ScopeTestDisableBean].
 */
class ScopeTestDisableGate {
    val entered = CompletableDeferred<Unit>()
    val released = CompletableDeferred<Unit>()

    companion object {
        @Volatile
        var armed: ScopeTestDisableGate? = null
    }
}
