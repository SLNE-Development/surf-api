package dev.slne.surf.api.spring.context.fixture.prototypeexport

import dev.slne.surf.api.spring.context.fixture.Greeting
import org.springframework.beans.factory.config.ConfigurableBeanFactory
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Service

@Service
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
class PrototypeGreeting : Greeting {
    override fun greet(): String = "prototype"
}
