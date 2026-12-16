package dev.slne.surf.api.minestom.player

import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.lang.reflect.Modifier
import java.util.function.Predicate

class SurfMinestomPlayerRulesTest {

    @Test
    fun `no subclass can override a viewer or viewable rule method`() {
        val playerClass = SurfMinestomPlayer::class.java
        val rules = listOf(
            playerClass.getMethod("updateViewerRule"),
            playerClass.getMethod("updateViewerRule", Predicate::class.java),
            playerClass.getMethod("updateViewableRule"),
            playerClass.getMethod("updateViewableRule", Predicate::class.java),
        )

        for (rule in rules) {
            assertTrue(Modifier.isFinal(rule.modifiers), "$rule is open to subclasses")
            assertSame(playerClass, rule.declaringClass, "$rule is inherited")
        }
    }
}
