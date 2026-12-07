package dev.rm20.thankmasvault

import com.hypixel.hytale.logger.HytaleLogger
import com.hypixel.hytale.server.core.plugin.JavaPlugin
import com.hypixel.hytale.server.core.plugin.JavaPluginInit
import dev.rm20.thankmasvault.registration.CommandRegister
import dev.rm20.thankmasvault.registration.ComponentRegister
import dev.rm20.thankmasvault.assets.registerAssets
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction
import com.melodic.thankmasnet.PlayerDataHandler
import com.melodic.thankmasnet.ThankmasNet
import dev.rm20.thankmasvault.commands.AdminEconomyCommand
import dev.rm20.thankmasvault.fishing.FishingBarrelInteraction
import dev.rm20.thankmasvault.fishing.PlayerRodProgressionComponent
import dev.rm20.thankmasvault.npc.dialogue.DeliveryDialogueIntegration
import dev.rm20.thankmasvault.npc.player.AppearanceHelper
import dev.rm20.thankmasvault.npc.player.NpcEmoteHandler
import dev.rm20.thankmasvault.npc.player.PlayerFoundNpcs
import dev.rm20.thankmasvault.registration.DialogueActionsRegister
import dev.rm20.thankmasvault.registration.NpcActionRegister
import dev.rm20.thankmasvault.storage.VaultStore
import dev.rm20.thankmasvault.utils.CameraUtil
import dev.rm20.thankmasvault.weapon.PlayerWeaponLoadoutComponent
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.logging.Level

class ThankmasVault(init: JavaPluginInit) : JavaPlugin(init) {
    companion object {
        val LOGGER: HytaleLogger = HytaleLogger.forEnclosingClass()

        @Volatile
        private var vaultStore: VaultStore? = null

        @JvmStatic
        fun recordRodUnlocked(player: UUID, rodId: String) {
            val store = vaultStore ?: return
            ThankmasNet.get().trackWrite(player, store.unlockRods(player, listOf(rodId)))
        }

        @JvmStatic
        fun recordWeaponUnlocked(player: UUID, weaponId: String) {
            val store = vaultStore ?: return
            ThankmasNet.get().trackWrite(player, store.unlockWeapons(player, listOf(weaponId)))
        }

        @JvmStatic
        fun recordWeaponEquipped(player: UUID, weaponId: String) {
            val store = vaultStore ?: return
            ThankmasNet.get().trackWrite(player, store.equipWeapon(player, weaponId))
        }

        @JvmStatic
        fun recordFoundNpcs(player: UUID, npcIds: Collection<String>) {
            val store = vaultStore ?: return
            if (npcIds.isEmpty()) return
            ThankmasNet.get().trackWrite(player, store.markFoundNpcs(player, npcIds))
        }
    }

    override fun start() {
        LOGGER.at(Level.INFO).log("Starting Thankmas vault!")
        AppearanceHelper.registerPosesToModelAsset()
        DeliveryDialogueIntegration.registerDispatcherHandler()
    }

    override fun setup() {
        registerAssets()
        CommandRegister.registerCommands(this)
        ComponentRegister.registerComponents(this)
        AdminEconomyCommand.registerBusHandler()

        val net = ThankmasNet.get()
        val store = VaultStore(net.core().db())
        store.migrate()
        vaultStore = store
        net.registerPlayerData(object : PlayerDataHandler {
            override fun name(): String = "ThankmasVault"

            override fun load(join: PlayerDataHandler.Join): CompletableFuture<Void> {
                return loadInto(store, join)
            }
        })

        NpcActionRegister.registerNpcActions(this)

        getCodecRegistry(Interaction.CODEC).register(
            "FishingBarrelInteraction",
            FishingBarrelInteraction::class.java,
            FishingBarrelInteraction.CODEC
        )

        DialogueActionsRegister.registerDialogueActions()
        NpcEmoteHandler.register(this)

        eventRegistry.registerGlobal(PlayerDisconnectEvent::class.java) { event ->
            CameraUtil.onPlayerDisconnect(event.playerRef)
        }
    }

    private fun loadInto(store: VaultStore, join: PlayerDataHandler.Join): CompletableFuture<Void> {
        val holder = join.holder()
        val savedRods = holder.getComponent(PlayerRodProgressionComponent.componentType)
        val savedWeapons = holder.getComponent(PlayerWeaponLoadoutComponent.componentType)
        val savedNpcs = holder.getComponent(PlayerFoundNpcs.componentType)

        return store.load(join.uuid()).thenCompose { data ->
            val rodComp = PlayerRodProgressionComponent().apply { unlockedRods = data.unlockedRods }
            val unrecordedRods = mutableListOf<String>()
            if (savedRods != null) {
                for (id in savedRods.unlockedRods) {
                    if (rodComp.unlockRod(id)) unrecordedRods.add(id)
                }
            }
            holder.putComponent(PlayerRodProgressionComponent.componentType, rodComp)

            val weaponComp = PlayerWeaponLoadoutComponent().apply {
                unlockedWeapons = data.unlockedWeapons
                equippedWeaponId = data.equippedWeapon
            }
            val unrecordedWeapons = mutableListOf<String>()
            if (savedWeapons != null) {
                for (id in savedWeapons.unlockedWeapons) {
                    if (weaponComp.unlockWeapon(id)) unrecordedWeapons.add(id)
                }
            }
            holder.putComponent(PlayerWeaponLoadoutComponent.componentType, weaponComp)

            val npcComp = PlayerFoundNpcs().apply { found = data.foundNpcs }
            val unrecordedNpcs = mutableListOf<String>()
            if (savedNpcs != null) {
                for (id in savedNpcs.getFound()) {
                    if (npcComp.add(id)) unrecordedNpcs.add(id)
                }
            }
            holder.putComponent(PlayerFoundNpcs.componentType, npcComp)

            CompletableFuture.allOf(
                store.unlockRods(join.uuid(), unrecordedRods),
                store.unlockWeapons(join.uuid(), unrecordedWeapons),
                store.markFoundNpcs(join.uuid(), unrecordedNpcs)
            )
        }
    }

    override fun shutdown() {
        NpcEmoteHandler.unregister()
        LOGGER.at(Level.INFO).log("Shutting down Thankmas vault!")
    }
}
