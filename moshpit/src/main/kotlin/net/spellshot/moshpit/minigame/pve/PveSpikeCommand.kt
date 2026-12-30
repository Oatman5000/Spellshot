package net.spellshot.moshpit.minigame.pve

import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.RemoveReason
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.math.vector.Transform
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.World
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import net.spellshot.core.functions.schedule
import net.spellshot.core.ext.requireGamePermission
import net.spellshot.core.ext.sendRawMessage
import net.spellshot.core.ext.transform
import net.spellshot.core.framework.dsl.SpellshotCommand
import net.spellshot.core.framework.dsl.buildCommandCollection
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.cos
import kotlin.math.sin

/**
 * Scratch state for the spike, kept outside the command.
 *
 * [PveSpikeCommand] hands its whole body to `SpellshotCommand`'s constructor, so
 * the command's own instance members do not exist while that lambda is being
 * built. A file-private object sidesteps the question entirely -- and the state
 * here is throwaway anyway: when `PveSession` lands it owns the live enemy list
 * and this goes away with the command.
 */
private object SpikeState {
    val logger = LoggerFactory.getLogger("spellshot.pve.spike")

    /** Far enough that the ring is not inside the player, close enough to aggro. */
    const val RING_RADIUS = 6.0

    /** waveId -> the entities it spawned, so `/pve clear` has something to remove. */
    val live = ConcurrentHashMap<Long, MutableList<Ref<EntityStore>>>()

    /** Breather between waves. Long enough to reload, short enough to stay tense. */
    const val WAVE_GAP_MS = 5000L

    /**
     * The run `/pve run` is driving, or null. One at a time, because
     * [PveWaveTracker.onWaveCleared] is a single field -- two runs would fight
     * over it. Real sessions get a tracker each; this does not need to.
     */
    @Volatile
    var run: SpikeRun? = null
}

/**
 * A chained set of waves: the vertical slice from PVE-DESIGN section 8 step 2,
 * minus doors, grants and the boss.
 *
 * Wave size scales [BASE_COUNT] + [STEP] per wave, which is the crudest possible
 * curve and deliberately so -- the scaling question in the design doc is still
 * open, and guessing at it here would bake a number in before the loop has been
 * played. What this exists to answer is whether the loop *feels* like anything.
 */
private class SpikeRun(
    val role: String,
    val totalWaves: Int,
    val anchor: Transform,
    val world: World,
    val playerRef: PlayerRef,
) {
    var wave = 0
        private set

    fun nextWave(): Int = ++wave
    fun isLast() = wave >= totalWaves
    fun countFor(n: Int) = BASE_COUNT + STEP * (n - 1)

    companion object {
        const val BASE_COUNT = 3
        const val STEP = 2
    }
}

/** Chat holds a few hundred lines; a thousand role names would blow past it. */
private const val ROLE_LIST_LIMIT = 40

/**
 * Opens a wave and spawns [count] of [role] in a ring around [anchor].
 *
 * Shared by `/pve spawn` and the `/pve run` chain so the two cannot drift. The
 * ring is rebuilt per enemy from a cloned transform: [Transform.position] is a
 * mutable Vector3d, so offsetting the original would walk the anchor outward one
 * enemy at a time and the "ring" would spiral away.
 */
private fun spawnRing(
    spawner: PveWaveSpawner,
    waves: PveWaveTracker,
    store: Store<EntityStore>,
    role: String,
    count: Int,
    anchor: Transform,
): Pair<Long, Int> {
    val waveId = waves.openWave()
    var spawned = 0
    repeat(count) { i ->
        val angle = (2.0 * Math.PI * i) / count
        val at = anchor.clone()
        at.position.add(
            cos(angle) * SpikeState.RING_RADIUS,
            0.0,
            sin(angle) * SpikeState.RING_RADIUS
        )
        spawned += spawner.spawn(
            store = store,
            roleName = role,
            count = 1,
            at = at,
            waveId = waveId,
            tier = role,
        ) { spawnedRef ->
            SpikeState.live.computeIfAbsent(waveId) { mutableListOf() } += spawnedRef
        }
    }
    return waveId to spawned
}

/**
 * The step-1 spike from PVE-DESIGN section 8: spawn a wave, kill it, and find out
 * whether the plugin can see that happen.
 *
 * Spawning is near-certain; the death signal is the real unknown, and every later
 * piece -- wave tables, zone gating, the boss -- is built on the assumption that
 * [PveEnemyDeathSystem] fires. This command exists to settle that in game before
 * any of it is written.
 *
 * It is deliberately crude. No session, no arena, no countdown: a wave is opened,
 * N of a named role are spawned in a ring around whoever typed the command, and
 * the clear callback shouts into chat. Role name is an argument rather than a
 * constant so a failed role can be swapped without a rebuild -- which matters
 * because the engine rejects abstract templates and only Variants are spawnable,
 * and the only way to find out which is which is to try one.
 *
 * `/pve clear` removes the wave's entities rather than killing them. That is on
 * purpose: a removed entity should NOT fire the death system, so a clear that
 * leaves the counter stuck is itself a useful result -- it says despawns and
 * disconnects need their own path and cannot lean on the death hook.
 *
 * One known limit: [PveWaveTracker.onWaveCleared] is a single field, so two
 * players spawning waves at once both report to whoever typed last. Real sessions
 * get their own tracker; this is not worth fixing in a spike.
 */
@Service
class PveSpikeCommand(
    waves: PveWaveTracker,
    spawner: PveWaveSpawner,
) : SpellshotCommand({
    buildCommandCollection("pve", "PVE prototype commands") {
        command.requireGamePermission("pve.admin")

        playerCommand("spawn", "Spawn a test wave around you") {
            val roleArg = required<String>("role", "NPC role name, e.g. Coffer_Goblin_Scrapper")
            val countArg = required<Int>("count", "How many to spawn")
            handle {
                val role = roleArg()
                val count = countArg().coerceIn(1, 20)

                // A one-off spawn cancels any chained run, so the run's own
                // clear-handler does not fire on this wave and queue a wave 2.
                SpikeState.run = null
                waves.onWaveCleared = { cleared ->
                    // Shouted, not just logged: the point of the spike is to see it
                    // happen from inside the game without tailing server.log.
                    playerRef.sendRawMessage("PVE: wave $cleared CLEARED")
                    SpikeState.logger.info("PVE: wave {} cleared", cleared)
                }

                val here = store.transform(ref).transform.clone()
                val (waveId, spawned) = spawnRing(spawner, waves, store, role, count, here)

                if (spawned == 0) {
                    playerRef.sendRawMessage(
                        "PVE: nothing spawned -- '$role' is missing, abstract, or failed " +
                            "validation. server.log says which."
                    )
                } else {
                    playerRef.sendRawMessage("PVE: wave $waveId -- $spawned x $role")
                }
            }
        }

        playerCommand("run", "Run N waves back to back, each bigger than the last") {
            val roleArg = required<String>("role", "NPC role name, e.g. Crawler_Void")
            val wavesArg = required<Int>("waves", "How many waves")
            handle {
                val role = roleArg()
                val total = wavesArg().coerceIn(1, 10)
                val anchor = store.transform(ref).transform.clone()

                val run = SpikeRun(role, total, anchor, world, playerRef)
                SpikeState.run = run

                waves.onWaveCleared = { cleared ->
                    val active = SpikeState.run
                    if (active !== run) {
                        // Superseded by another /pve run or a /pve spawn. Say
                        // nothing: the newer run owns the chat now.
                        SpikeState.logger.info("PVE: wave {} cleared for a stale run", cleared)
                    } else if (run.isLast()) {
                        SpikeState.run = null
                        run.playerRef.sendRawMessage("PVE: ZONE CLEARED -- ${run.totalWaves} waves")
                        SpikeState.logger.info("PVE: run finished after {} waves", run.totalWaves)
                    } else {
                        val next = run.wave + 1
                        run.playerRef.sendRawMessage(
                            "PVE: wave ${run.wave} clear -- wave $next in " +
                                "${SpikeState.WAVE_GAP_MS / 1000}s"
                        )
                        // The tracker fires this from the world thread, but the gap
                        // is a scheduled task that resumes on a pool thread. Spawning
                        // must go back through world.execute or it touches the Store
                        // off-thread.
                        schedule(SpikeState.WAVE_GAP_MS) {
                            run.world.execute {
                                if (SpikeState.run !== run) return@execute
                                val n = run.nextWave()
                                val count = run.countFor(n)
                                val (_, got) = spawnRing(
                                    spawner, waves, run.world.entityStore.store,
                                    run.role, count, run.anchor
                                )
                                run.playerRef.sendRawMessage(
                                    "PVE: wave $n of ${run.totalWaves} -- $got x ${run.role}"
                                )
                                if (got == 0) {
                                    SpikeState.run = null
                                    run.playerRef.sendRawMessage(
                                        "PVE: run aborted -- wave $n spawned nothing"
                                    )
                                }
                            }
                        }
                    }
                }

                val first = run.nextWave()
                val (_, spawned) = spawnRing(
                    spawner, waves, store, role, run.countFor(first), anchor
                )
                if (spawned == 0) {
                    SpikeState.run = null
                    playerRef.sendRawMessage(
                        "PVE: nothing spawned -- '$role' is missing, abstract, or failed " +
                            "validation. server.log says which."
                    )
                } else {
                    playerRef.sendRawMessage(
                        "PVE: run started -- $total waves of $role, " +
                            "wave 1 is $spawned"
                    )
                }
            }
        }

        playerCommand("stop", "Abandon the current chained run") {
            handle {
                if (SpikeState.run == null) {
                    playerRef.sendRawMessage("PVE: no run in progress")
                    return@handle
                }
                SpikeState.run = null
                playerRef.sendRawMessage("PVE: run stopped -- live enemies left alone, /pve clear removes them")
            }
        }

        playerCommand("roles", "List spawnable NPC roles matching a substring") {
            val filterArg = required<String>("filter", "Case-insensitive substring, or 'all'")
            handle {
                // getRoleTemplateNames(true) filters to roles whose Builder is
                // spawnable, which is exactly the abstract-template distinction
                // that makes a role fail at spawn time. Reading it here beats
                // guessing names out of the asset tree and rebuilding each time.
                val npc = com.hypixel.hytale.server.npc.NPCPlugin.get()
                if (npc == null) {
                    playerRef.sendRawMessage("PVE: NPCPlugin unavailable")
                    return@handle
                }
                val filter = filterArg()
                val all = npc.getRoleTemplateNames(true)
                val hits =
                    if (filter.equals("all", true)) all
                    else all.filter { it.contains(filter, ignoreCase = true) }

                if (hits.isEmpty()) {
                    playerRef.sendRawMessage("PVE: no spawnable role matches '$filter' (${all.size} total)")
                    return@handle
                }
                playerRef.sendRawMessage("PVE: ${hits.size} spawnable of ${all.size} total")
                hits.sorted().take(ROLE_LIST_LIMIT).forEach { playerRef.sendRawMessage(" - $it") }
                if (hits.size > ROLE_LIST_LIMIT) {
                    playerRef.sendRawMessage(" ... ${hits.size - ROLE_LIST_LIMIT} more; narrow the filter")
                }
            }
        }

        playerCommand("status", "Show live PVE waves") {
            handle {
                val ids = SpikeState.live.keys.sorted()
                if (ids.isEmpty()) {
                    playerRef.sendRawMessage("PVE: no waves tracked")
                    return@handle
                }
                for (id in ids) {
                    playerRef.sendRawMessage(
                        "PVE: wave $id -- ${waves.remaining(id)} alive of " +
                            "${SpikeState.live[id]?.size ?: 0} spawned, active=${waves.isActive(id)}"
                    )
                }
            }
        }

        playerCommand("clear", "Remove every tracked PVE entity") {
            handle {
                var removed = 0
                var stale = 0
                for (enemyRef in SpikeState.live.values.flatten()) {
                    // A ref to an enemy that already died is not an error worth a
                    // stack trace. Store.removeEntity validates the ref and throws
                    // IllegalStateException("Invalid entity reference!") on a dead
                    // one, which spammed five traces the first time this ran on an
                    // already-cleared wave. Nothing prunes `live` on death -- the
                    // death system does not know about this map -- so checking
                    // validity here is the fix.
                    if (!enemyRef.isValid) {
                        stale++
                        continue
                    }
                    runCatching { store.removeEntity(enemyRef, RemoveReason.REMOVE) }
                        .onSuccess { removed++ }
                        .onFailure { SpikeState.logger.warn("PVE: clear failed", it) }
                }
                SpikeState.live.clear()
                waves.reset()
                playerRef.sendRawMessage(
                    "PVE: removed $removed, skipped $stale already dead, tracker reset"
                )
            }
        }
    }
})
