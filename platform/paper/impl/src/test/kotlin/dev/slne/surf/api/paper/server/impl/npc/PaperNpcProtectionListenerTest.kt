package dev.slne.surf.api.paper.server.impl.npc

import dev.slne.surf.api.npc.impl.NpcState
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.kyori.adventure.text.Component
import org.bukkit.entity.LivingEntity
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.entity.EntityPotionEffectEvent
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import kotlin.test.assertNotNull

class PaperNpcProtectionListenerTest {

    private val fake = FakeNpcServer()
    private val listener = PaperNpcProtectionListener(fake.platform)
    private val other = mockk<LivingEntity>(relaxed = true)

    init {
        val state = NpcState(fake.location, nameTag = Component.text("Guide"))
        assertNotNull(fake.platform.spawn(fake.npc(), state))
    }

    @AfterEach
    fun closeServer() {
        fake.close()
    }

    @Test
    fun `damage to either entity of a body is cancelled and no other damage`() {
        for (entity in listOf(fake.mannequin, fake.nameTag)) {
            val event = mockk<EntityDamageEvent>(relaxed = true)
            every { event.entity } returns entity

            listener.onDamage(event)

            verify { event.isCancelled = true }
        }
        val event = mockk<EntityDamageEvent>(relaxed = true)
        every { event.entity } returns other

        listener.onDamage(event)

        verify(exactly = 0) { event.isCancelled = any() }
    }

    @Test
    fun `a potion effect on a body is cancelled and no other effect`() {
        val onBody = mockk<EntityPotionEffectEvent>(relaxed = true)
        every { onBody.entity } returns fake.mannequin
        val onOther = mockk<EntityPotionEffectEvent>(relaxed = true)
        every { onOther.entity } returns other

        listener.onPotionEffect(onBody)
        listener.onPotionEffect(onOther)

        verify { onBody.isCancelled = true }
        verify(exactly = 0) { onOther.isCancelled = any() }
    }
}
