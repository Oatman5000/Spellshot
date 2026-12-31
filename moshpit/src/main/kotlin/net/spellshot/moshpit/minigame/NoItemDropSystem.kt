package net.spellshot.moshpit.minigame

import com.hypixel.hytale.component.ArchetypeChunk
import com.hypixel.hytale.component.CommandBuffer
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.component.query.Query
import com.hypixel.hytale.component.system.EntityEventSystem
import com.hypixel.hytale.protocol.GameMode
import com.hypixel.hytale.server.core.entity.entities.Player
import com.hypixel.hytale.server.core.event.events.ecs.DropItemEvent
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import net.spellshot.core.framework.EcsService

/**
 * Dropping items is Creative-only.
 *
 * Reported after the 0.4.0 launch: players could throw their loadout weapons on
 * the ground in moshpit. Nothing had ever prevented it -- this is not a
 * regression, it has been possible since the port and simply went unnoticed.
 *
 * It matters because a loadout is meant to be the thing you chose, for the whole
 * round. A dropped gun is one another player can pick up, which hands them a
 * weapon their level may not have unlocked and quietly routes around
 * [net.spellshot.moshpit.loadout.LoadoutService]. It also strands the owner
 * weaponless until the next respawn, with no way to get it back.
 *
 * Same shape as [NoBreakOutsideCreativeSystem] and [NoPlaceOutsideCreativeSystem]
 * next door, for the same reason: `DropItemEvent` extends `CancellableEcsEvent`,
 * so the action can simply be vetoed per player. The game-mode check is what
 * keeps the server operator able to drop things while building an arena in
 * Creative.
 *
 * **It must be `PlayerRequest`, not `Drop`, and not the outer class.**
 * `DropItemEvent` itself is only a holder -- nothing fires it, so a system
 * registered against it would compile, register, and silently never run.
 * Of the two nested events:
 *
 *  - `PlayerRequest` (inventorySectionId, slotId) is fired by
 *    `InventoryPacketHandler` -- the player pressing the drop key or dragging a
 *    stack out of the inventory. This is the player ACTION, and cancelling it
 *    stops the drop before anything is spawned.
 *  - `Drop` (itemStack, throwSpeed) is fired by `ItemUtils` whenever a dropped
 *    item entity is created, whatever the cause. Vetoing that would also block
 *    server-side drops that have nothing to do with a player throwing a gun.
 *
 * Note this cancels the drop ACTION, not item loss on death. `DropOnDeath` is a
 * separate per-item field and is already false on every firearm, so dying has
 * never scattered a loadout.
 */
@EcsService
class NoItemDropOutsideCreativeSystem :
    EntityEventSystem<EntityStore, DropItemEvent.PlayerRequest>(
        DropItemEvent.PlayerRequest::class.java
    ) {

    override fun getQuery(): Query<EntityStore> = Player.getComponentType()

    override fun handle(
        index: Int,
        chunk: ArchetypeChunk<EntityStore>,
        store: Store<EntityStore>,
        buffer: CommandBuffer<EntityStore>,
        event: DropItemEvent.PlayerRequest
    ) {
        val player = chunk.getComponent(index, Player.getComponentType()) ?: return
        if (player.gameMode != GameMode.Creative) event.isCancelled = true
    }
}
