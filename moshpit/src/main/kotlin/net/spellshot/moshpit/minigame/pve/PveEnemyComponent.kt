package net.spellshot.moshpit.minigame.pve

import com.hypixel.hytale.codec.Codec
import com.hypixel.hytale.component.Component
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import net.spellshot.core.framework.ComponentDescriptor
import net.spellshot.core.ext.builderCodec
import net.spellshot.core.ext.property

/**
 * Marks an NPC as belonging to a PVE wave.
 *
 * This is what makes wave completion knowable. The death system queries this
 * component rather than guessing from position or entity type, so an alien that
 * wanders, gets pushed, or is killed by anything at all still decrements the
 * right wave.
 *
 * Same shape as ThrowExplosiveComponent, which has been carrying grenade state
 * through the ECS since before the 0.8.3 port -- a plain data component plus a
 * ComponentDescriptor, registered at setup with everything else.
 *
 * [waveId] is a monotonically increasing counter rather than the wave number.
 * A wave number repeats every run, and a stale alien left alive across a restart
 * would otherwise decrement a wave it was never part of.
 */
class PveEnemyComponent(
    var waveId: Long = 0,
    var tier: String? = null,
) : Component<EntityStore> {

    override fun clone() = PveEnemyComponent(waveId = waveId, tier = tier)

    companion object : ComponentDescriptor<PveEnemyComponent>(
        PveEnemyComponent::class.java,
        ::PveEnemyComponent, {
            builderCodec(::PveEnemyComponent)
                .property(PveEnemyComponent::waveId, Codec.LONG)
                .property(PveEnemyComponent::tier, Codec.STRING)
        }
    )
}
