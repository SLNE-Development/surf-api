package dev.slne.surf.api.paper.server.impl.npc

import io.mockk.every
import io.mockk.mockk
import io.papermc.paper.threadedregions.scheduler.EntityScheduler
import io.papermc.paper.threadedregions.scheduler.ScheduledTask
import java.util.function.Consumer

/**
 * The delayed and repeating tasks of one entity scheduler, which [runTicks] runs in the order in
 * which they were scheduled.
 */
internal class FakeEntityTasks {
    private val tasks = ArrayList<Task>()
    private var currentTick = 0L

    val scheduler = mockk<EntityScheduler>(relaxed = true)

    init {
        every { scheduler.runDelayed(any(), any(), any(), any()) } answers {
            add(action = secondArg(), delay = arg(3), period = null)
        }
        every { scheduler.runAtFixedRate(any(), any(), any(), any(), any()) } answers {
            add(action = secondArg(), delay = arg(3), period = arg(4))
        }
    }

    fun runTicks(ticks: Int) {
        repeat(ticks) {
            currentTick++
            for (task in tasks.toList()) {
                if (task.dueTick == currentTick) {
                    run(task)
                }
            }
        }
    }

    private fun add(action: Consumer<ScheduledTask>, delay: Long, period: Long?): ScheduledTask {
        val handle = mockk<ScheduledTask>(relaxed = true)
        val task = Task(action, handle, dueTick = currentTick + delay, period = period)
        tasks.add(task)
        every { handle.cancel() } answers {
            tasks.remove(task)

            ScheduledTask.CancelledState.CANCELLED_BY_CALLER
        }

        return handle
    }

    private fun run(task: Task) {
        if (task !in tasks) return

        if (task.period == null) {
            tasks.remove(task)
        } else {
            task.dueTick += task.period
        }

        task.action.accept(task.handle)
    }

    private class Task(
        val action: Consumer<ScheduledTask>,
        val handle: ScheduledTask,
        var dueTick: Long,
        val period: Long?,
    )
}
