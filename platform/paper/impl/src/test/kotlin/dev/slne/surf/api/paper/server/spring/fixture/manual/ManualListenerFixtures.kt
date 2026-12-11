package dev.slne.surf.api.paper.server.spring.fixture.manual

import dev.slne.surf.api.paper.event.SingleListener
import dev.slne.surf.api.paper.server.spring.fixture.mixed.FixtureEvent
import dev.slne.surf.api.spring.ManualListenerRegistration
import org.springframework.stereotype.Component

@Component
@ManualListenerRegistration
class ManualSingleListener : SingleListener<FixtureEvent>() {

    override fun FixtureEvent.onEvent() {
    }
}
