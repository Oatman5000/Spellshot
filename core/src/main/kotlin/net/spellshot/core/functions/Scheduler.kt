package net.spellshot.core.functions

import com.hypixel.hytale.server.core.task.TaskRegistry
import net.spellshot.core.framework.SpellshotPlugin
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Update 8 removed HytaleServer.SCHEDULED_EXECUTOR along with World.scheduleAfter
 * and AssetMonitor.runTask, replacing the single-threaded server scheduler with a
 * per-plugin [TaskRegistry]. The method names and the returned futures are the
 * same, so the call sites below are unchanged apart from where the registry comes
 * from.
 *
 * It is deliberately the *plugin's* registry rather than HytaleServer's: the
 * server's own copy carries the note "Plugins schedule through
 * PluginBase#getTaskRegistry() so their tasks stop when they unload". Going
 * through the plugin means a reload cancels our timers for us, which the old
 * executor never did -- the HUD re-apply and vote countdown timers used to
 * survive a plugin reload and fire against a dead context.
 *
 * Resolved per call rather than cached, because this file is loaded before the
 * plugin finishes setup and a cached registry would capture a half-built plugin.
 */
private val registry: TaskRegistry
    get() = SpellshotPlugin.plugin.taskRegistry

fun schedule(delayInMillis: Long, block: () -> Unit): ScheduleTask {
    val future = registry.schedule(Runnable { block() }, delayInMillis, TimeUnit.MILLISECONDS)
    return ScheduleTask(future)
}

fun schedule(delayInMillis: Long, repeatInMillis: Long, block: (task: ScheduleTask) -> Unit): ScheduleTask {
    val task = ScheduleTask()
    val future = registry.scheduleAtFixedRate(
        Runnable { block(task) },
        delayInMillis,
        repeatInMillis,
        TimeUnit.MILLISECONDS
    )
    task.scheduleFuture = future
    return task
}

data class ScheduleTask(
    var scheduleFuture: ScheduledFuture<*>? = null
) {
    fun cancel() {
        scheduleFuture?.cancel(false)
    }
}
