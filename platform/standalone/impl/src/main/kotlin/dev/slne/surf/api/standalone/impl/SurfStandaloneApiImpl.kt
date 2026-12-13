package dev.slne.surf.api.standalone.impl

import dev.slne.surf.api.core.server.impl.SurfApiCoreImpl
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.audience.Audience
import org.springframework.stereotype.Service
import java.util.*

@Service
internal class SurfStandaloneApiImpl : SurfApiCoreImpl() {

    override fun sendPlayerToServer(playerUuid: UUID, server: String) {
        throw UnsupportedOperationException(
            "sendPlayerToServer is not supported in standalone mode",
        )
    }

    @InternalSurfApi
    override fun getPlayer(playerUuid: UUID): Any? = null

    override fun isPlayer(audience: Audience): Boolean {
        return false
    }
}
