package net.spellshot.moshpit.item.interaction

import com.hypixel.hytale.server.core.event.events.player.PlayerInputActionEvent
import com.hypixel.hytale.server.core.plugin.JavaPlugin
import net.spellshot.core.framework.HytaleService
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * Binds R to reload, replacing "bind Use Ability 1 to R by hand".
 *
 * Update 8 is the first version where a server plugin can claim a key. It added the
 * InputActionDefinition asset type, PluginBase#registerInputAction and
 * PlayerInputActionEvent. The asset lives at
 * Server/InputActions/Spellshot_Reload.json and declares Keycode "R".
 *
 * STAGE 1 OF 2, deliberately. This proves the two things that have no vanilla
 * precedent and that nothing offline can settle:
 *
 *   1. that the InputActionDefinition asset loads at all -- no vanilla asset of this
 *      type exists, and the boot tally reported InputActionDefinition: 0, so the
 *      folder name and field spelling are inferred from AssetRegistryLoader and the
 *      codec's own field names rather than from a working example;
 *   2. that pressing R actually reaches the server as this action id.
 *
 * Stage 2 then fires the gun's reload. That part is NOT done here because reload is
 * per-gun: ReloadInteraction reads `ammo` and `ammoItemId` from each firearm's own
 * asset (AR14_Reload and friends), so a single global interaction cannot know a given
 * gun's magazine size, and PlayerInputActionEvent carries only the player, the action
 * id and the trigger -- no InteractionContext or CommandBuffer to run a named chain
 * with. Wiring that needs the dispatch API confirmed, which the Update 8 sources jar
 * would settle.
 *
 * Reload stays on Ability1 meanwhile, so this is purely additive: if the asset never
 * loads, or R never arrives, nothing that works today stops working.
 */
@Service
class ReloadInputAction(
    private val plugin: JavaPlugin,
    hytaleService: HytaleService,
) {

    init {
        hytaleService.onSetup {
            // Guarded: a wrong folder or field name should cost this one feature and
            // leave a line in the log, not take the plugin's setup down with it. An
            // @OnStart failure earlier today left a class permanently uninitialisable
            // and crashed every world that touched it.
            runCatching {
                plugin.registerInputAction(
                    PlayerInputActionEvent.Started::class.java,
                    ACTION_ID
                ) { event ->
                    logger.info(
                        "Reload input action fired: actionId={} trigger={}",
                        event.actionId, event.trigger
                    )
                }
                logger.info("Registered input action '{}' (R)", ACTION_ID)
            }.onFailure {
                logger.error("Could not register input action '{}'; reload stays on Ability1", ACTION_ID, it)
            }
        }
    }

    companion object {
        /** Must match the asset's file name in Server/InputActions/. */
        private const val ACTION_ID = "Spellshot_Reload"
        private val logger = LoggerFactory.getLogger(ReloadInputAction::class.java)
    }
}
