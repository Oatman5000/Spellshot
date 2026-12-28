package net.spellshot.moshpit.item.interaction

import com.hypixel.hytale.codec.builder.BuilderCodec
import com.hypixel.hytale.protocol.InteractionType
import com.hypixel.hytale.server.core.entity.InteractionContext
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction
import org.slf4j.LoggerFactory

/**
 * Routes the R key to the held gun's own reload chain.
 *
 * The R binding is a single InputActionDefinition, and that asset maps a trigger to
 * exactly one interaction name. Reload is per-gun, so the name points here and this
 * resolves the right chain at run time.
 *
 * Two things were wrong in the first version, both found by testing rather than by
 * reading:
 *
 * 1. It called `Interaction.handle(...)` on the per-gun chain. That fires the chain's
 *    immediate effects but does not DRIVE it -- a reload is a timed chain (RunTime
 *    2.25 with a Next step) and the interaction manager advances it. The symptom was
 *    "Reload: routing 'Revolver_Reload'" in the log on every press while the revolver
 *    never actually reloaded. InteractionContext.execute(RootInteraction) runs it
 *    properly, which is why each gun now gets a small RootInteraction wrapper in
 *    Server/Item/RootInteractions/Spellshot/.
 *
 * 2. It derived the chain name as "<itemId>_Reload". That is wrong for two of the
 *    nine firearms: the Thompson's item id is `Thompson` but its chain is
 *    `Tomy_Reload`, and the M40 reuses `DoubleBarrel_Reload`. Those two would have
 *    silently done nothing. The per-gun root assets carry the mapping instead of this
 *    code guessing it.
 *
 * Reload also stays on Ability1, so this is additive: if a root is missing the player
 * can still reload the old way, and the miss is logged rather than swallowed.
 */
class ReloadHeldWeaponInteraction : SimpleInstantInteraction() {

    override fun firstRun(type: InteractionType, context: InteractionContext, cooldownHandler: CooldownHandler) {
        val itemType = context.originalItemType ?: run {
            logger.info("Reload: key pressed with no held item")
            return
        }
        val itemId = itemType.id
        val rootId = "${itemId}_Reload_Root"
        val root = RootInteraction.getAssetMap().getAsset(rootId) ?: run {
            // Not every held item is a firearm -- the knife and grenades have no
            // reload -- so this is not a warning. Kept at INFO while the feature is
            // young: "R did nothing on this gun" and "R never got here" have to be
            // distinguishable in the log, and only one of them prints.
            logger.info("Reload: no root '{}' for held item '{}' (not a firearm?)", rootId, itemId)
            return
        }
        logger.info("Reload: executing '{}' for held item '{}'", rootId, itemId)
        runCatching {
            context.execute(root)
        }.onFailure {
            logger.error("Reload root '{}' failed", rootId, it)
        }
    }

    companion object {
        private val logger = LoggerFactory.getLogger(ReloadHeldWeaponInteraction::class.java)

        val CODEC: BuilderCodec<ReloadHeldWeaponInteraction> =
            BuilderCodec.builder(
                ReloadHeldWeaponInteraction::class.java,
                { ReloadHeldWeaponInteraction() },
                SimpleInstantInteraction.CODEC
            ).build()
    }
}
