package dev.slne.surf.api.minestom.server.mixin;

import dev.slne.surf.api.minestom.server.impl.MojangRequests;
import net.minestom.server.utils.mojang.MojangUtils;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Redirects profile lookups and login checks through {@link MojangRequests}.
 */
@Mixin(MojangUtils.class)
abstract class MojangUtilsMixin {

    @ModifyVariable(
        method = "retrieve(Ljava/lang/String;)Lcom/google/gson/JsonObject;",
        at = @At("HEAD"),
        argsOnly = true,
        remap = false,
        name = "url"
    )
    private static String surf$redirectToAuthServer(final String url) {
        return MojangRequests.redirect(url);
    }
}
