package dev.slne.surf.api.paper.server.placeholder.fixture.ambiguous

import dev.slne.surf.api.paper.placeholder.PlaceholderExpansion
import org.springframework.stereotype.Component

@PlaceholderExpansion("ambiguous", placeholders = [SharedPlaceholders::class])
class AmbiguousExpansion

interface SharedPlaceholders

@Component
class FirstPlaceholders : SharedPlaceholders

@Component
class SecondPlaceholders : SharedPlaceholders
