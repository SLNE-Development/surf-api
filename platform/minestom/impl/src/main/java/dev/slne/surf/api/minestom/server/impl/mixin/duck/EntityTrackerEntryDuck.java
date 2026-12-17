package dev.slne.surf.api.minestom.server.impl.mixin.duck;

import dev.slne.surf.api.shared.api.util.InternalSurfApi;
import net.minestom.server.coordinate.Point;
import org.jspecify.annotations.Nullable;

@InternalSurfApi
public interface EntityTrackerEntryDuck {

    @Nullable
    Point surf$lastPosition();
}
