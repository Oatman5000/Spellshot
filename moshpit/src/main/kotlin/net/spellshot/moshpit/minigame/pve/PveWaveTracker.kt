package net.spellshot.moshpit.minigame.pve

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Counts what a wave spawned against what has died.
 *
 * One tracker holds every live wave, keyed by the id handed out by [openWave].
 * That id is monotonic rather than the wave number: a wave number repeats every
 * run, and an alien left alive across a restart would otherwise decrement a wave
 * it was never part of.
 *
 * Thread safety is not optional here. Spawns are issued from whatever thread
 * runs the wave, while deaths arrive on the world thread through
 * [PveEnemyDeathSystem], so the counters are atomic and the map is concurrent.
 */
@Service
class PveWaveTracker {

    private val nextId = AtomicLong(1)

    /** waveId -> how many of that wave are still alive. */
    private val alive = ConcurrentHashMap<Long, Int>()

    /** Called when a wave's last enemy dies. Set by the session. */
    @Volatile
    var onWaveCleared: ((Long) -> Unit)? = null

    /** Opens a wave and returns its id. Nothing is counted until [onEnemySpawned]. */
    fun openWave(): Long = nextId.getAndIncrement().also { alive[it] = 0 }

    fun onEnemySpawned(waveId: Long) {
        alive.merge(waveId, 1, Int::plus)
    }

    /**
     * Records a death and returns how many of that wave remain.
     *
     * Returns -1 for an unknown wave, which means an enemy outlived its wave --
     * worth logging rather than silently ignoring, because it means something
     * cleared a wave early.
     */
    fun onEnemyDied(waveId: Long): Int {
        val remaining = alive.computeIfPresent(waveId) { _, n -> (n - 1).coerceAtLeast(0) }
            ?: return -1
        if (remaining == 0) {
            alive.remove(waveId)
            runCatching { onWaveCleared?.invoke(waveId) }
                .onFailure { logger.error("wave-cleared handler failed for wave {}", waveId, it) }
        }
        return remaining
    }

    fun remaining(waveId: Long): Int = alive[waveId] ?: 0

    fun isActive(waveId: Long): Boolean = alive.containsKey(waveId)

    /** Drops every wave. For session end -- the enemies themselves are removed separately. */
    fun reset() {
        alive.clear()
    }

    companion object {
        private val logger = LoggerFactory.getLogger(PveWaveTracker::class.java)
    }
}
