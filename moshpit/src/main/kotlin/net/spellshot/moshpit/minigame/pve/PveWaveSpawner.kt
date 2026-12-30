package net.spellshot.moshpit.minigame.pve

import com.hypixel.hytale.assetstore.map.AssetMapWithIndexes
import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.math.vector.Transform
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import com.hypixel.hytale.server.npc.NPCPlugin
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * Spawns a wave of aliens at marker positions.
 *
 * The call chain is the one the vanilla `/npc spawn` command uses:
 *
 *   NPCPlugin.get().getIndex(roleName)          -> role index, or NOT_FOUND
 *   forceValidation(index) + testAndValidateRole -> role is usable
 *   tryGetCachedValidRole(index).isSpawnable     -> not an abstract template
 *   spawnEntity(store, index, pos, rot, model, postSpawn)
 *                                               -> Pair<Ref, NPCComponent>
 *
 * Two details worth keeping:
 *
 * `spawnModel` is null. The command derives one to support its --randomModel and
 * skin flags; a wave wants the role's own model, and the parameter is nullable.
 *
 * `postSpawn` is where [PveEnemyComponent] is attached. It runs with the new
 * entity's Ref and Store, which is the one moment the enemy is guaranteed to
 * exist and be addressable. Attaching later would race the alien's first tick --
 * and an alien that dies before being tagged never decrements its wave, which
 * would hang the run forever.
 *
 * Abstract roles are rejected by the engine with "Abstract role templates cannot
 * be spawned directly - a variant needs to be created!", which is the same thing
 * the asset survey found: the spawnable alien configs are all Variants.
 */
@Service
class PveWaveSpawner(private val tracker: PveWaveTracker) {

    /**
     * Spawns [count] of [roleName] at [at], tagging each with [waveId].
     *
     * Returns how many actually spawned. A short count is not fatal -- the
     * tracker only counts what really appeared, so the wave still completes --
     * but it is logged, because silently spawning three of eight would read in
     * game as a wave that was simply too easy.
     */
    fun spawn(
        store: Store<EntityStore>,
        roleName: String,
        count: Int,
        at: Transform,
        waveId: Long,
        tier: String? = null,
        onSpawned: ((Ref<EntityStore>) -> Unit)? = null,
    ): Int {
        val npc = NPCPlugin.get() ?: run {
            logger.error("PVE: NPCPlugin unavailable; cannot spawn '{}'", roleName)
            return 0
        }

        val index = npc.getIndex(roleName)
        if (index == AssetMapWithIndexes.NOT_FOUND) {
            logger.error("PVE: no NPC role named '{}'", roleName)
            return 0
        }

        npc.forceValidation(index)
        if (!npc.testAndValidateRole(npc.getRoleBuilderInfo(index))) {
            logger.error("PVE: role '{}' failed validation", roleName)
            return 0
        }
        val builder = npc.tryGetCachedValidRole(index)
        if (builder == null || !builder.isSpawnable) {
            logger.error(
                "PVE: role '{}' is not spawnable -- abstract templates need a Variant", roleName
            )
            return 0
        }

        var spawned = 0
        repeat(count) { i ->
            runCatching {
                npc.spawnEntity(
                    store, index, at.position, at.rotation, null
                ) { _, ref, spawnStore ->
                    // Tag it the moment it exists; see the class comment.
                    spawnStore.addComponent(
                        ref,
                        PveEnemyComponent.componentType,
                        PveEnemyComponent(waveId = waveId, tier = tier ?: roleName)
                    )
                    tracker.onEnemySpawned(waveId)
                    onSpawned?.invoke(ref)
                }
            }.onSuccess { pair ->
                // spawnEntity returns null for an invalid role index rather than
                // throwing, so "did not throw" is not "spawned". Counting the
                // return is what keeps the tracker honest: a null here would
                // otherwise inflate the wave by one enemy that never existed,
                // and the wave would never clear.
                if (pair != null) spawned++
                else logger.error("PVE: spawn {} of '{}' returned null", i + 1, roleName)
            }.onFailure { logger.error("PVE: spawn {} of '{}' failed", i + 1, roleName, it) }
        }

        if (spawned != count) {
            logger.warn("PVE: wanted {} x '{}', spawned {}", count, roleName, spawned)
        } else {
            logger.info("PVE: spawned {} x '{}' for wave {}", spawned, roleName, waveId)
        }
        return spawned
    }

    companion object {
        private val logger = LoggerFactory.getLogger(PveWaveSpawner::class.java)
    }
}
