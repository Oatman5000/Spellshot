package net.spellshot.moshpit.minigame.pve

import com.hypixel.hytale.component.CommandBuffer
import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.component.query.Query
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent
import com.hypixel.hytale.server.core.modules.entity.damage.DeathSystems
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import net.spellshot.core.framework.EcsService
import org.slf4j.LoggerFactory

/**
 * Counts PVE enemies as they die, so a wave knows when it is finished.
 *
 * This is `MiniGameDeathHandler` with one thing changed. That class extends the
 * same `DeathSystems.OnDeathSystem` and is player-specific only because its
 * `getQuery()` returns `Player.getComponentType()`. Querying
 * [PveEnemyComponent] instead gives the identical hook for aliens.
 *
 * Querying the component rather than the entity type matters: it means an alien
 * killed by fall damage, by another alien, or by anything else still counts, and
 * nothing that was not spawned by a wave can ever decrement one.
 */
@EcsService
class PveEnemyDeathSystem(private val waves: PveWaveTracker) : DeathSystems.OnDeathSystem() {

    override fun getQuery(): Query<EntityStore> = PveEnemyComponent.componentType

    override fun onComponentAdded(
        ref: Ref<EntityStore>,
        comp: DeathComponent,
        store: Store<EntityStore>,
        buffer: CommandBuffer<EntityStore>
    ) {
        val enemy = store.getComponent(ref, PveEnemyComponent.componentType) ?: return
        val remaining = waves.onEnemyDied(enemy.waveId)
        logger.info(
            "PVE: enemy down (tier={} wave={}) -- {} left",
            enemy.tier ?: "?", enemy.waveId, remaining
        )
    }

    companion object {
        private val logger = LoggerFactory.getLogger(PveEnemyDeathSystem::class.java)
    }
}
