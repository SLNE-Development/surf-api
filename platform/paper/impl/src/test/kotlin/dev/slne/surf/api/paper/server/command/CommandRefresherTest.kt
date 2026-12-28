package dev.slne.surf.api.paper.server.command

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.papermc.paper.threadedregions.scheduler.EntityScheduler
import io.papermc.paper.threadedregions.scheduler.ScheduledTask
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import java.util.*
import java.util.function.Consumer
import kotlin.test.Test
import kotlin.test.assertEquals

class CommandRefresherTest {

    private val plugin = mockk<Plugin>()
    private val tasks = ArrayList<Consumer<ScheduledTask>>()
    private val retirements = ArrayList<Runnable>()
    private var isRetired = false
    private val entityScheduler = mockk<EntityScheduler> {
        every { run(plugin, any(), any()) } answers {
            if (isRetired) {
                null
            } else {
                tasks += secondArg<Consumer<ScheduledTask>>()
                retirements += thirdArg<Runnable>()
                mockk()
            }
        }
    }
    private val playerUuid = UUID.randomUUID()
    private val player = mockk<Player>(relaxUnitFun = true) {
        every { uniqueId } returns playerUuid
        every { scheduler } returns entityScheduler
    }
    private val refresher = CommandRefresher(plugin)

    @Test
    fun `many calls before the task runs send one tree on the thread of the player`() {
        repeat(100) { refresher.refresh(player) }

        assertEquals(1, tasks.size)
        verify(exactly = 0) { player.updateCommands() }

        tasks.single().accept(mockk())

        verify(exactly = 1) { player.updateCommands() }
    }

    @Test
    fun `a call after the tree was sent schedules the next one`() {
        refresher.refresh(player)
        tasks.single().accept(mockk())

        refresher.refresh(player)

        assertEquals(2, tasks.size)
    }

    @Test
    fun `a call while the tree is sent schedules the next one`() {
        every { player.updateCommands() } answers { refresher.refresh(player) }

        refresher.refresh(player)
        tasks.single().accept(mockk())

        assertEquals(2, tasks.size)
    }

    @Test
    fun `a player who left does not block a later call`() {
        refresher.refresh(player)
        retirements.single().run()
        isRetired = true
        refresher.refresh(player)
        isRetired = false

        refresher.refresh(player)

        assertEquals(2, tasks.size)
        verify(exactly = 0) { player.updateCommands() }
    }
}
