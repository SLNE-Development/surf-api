package dev.slne.surf.api.spring.context.fixture.prototypeprivate

import dev.slne.surf.api.spring.context.fixture.Helper
import org.springframework.beans.factory.config.ConfigurableBeanFactory
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Service

@Service
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
class PrototypeHelper : Helper
