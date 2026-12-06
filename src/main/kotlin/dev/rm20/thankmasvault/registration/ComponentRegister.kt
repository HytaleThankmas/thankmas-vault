package dev.rm20.thankmasvault.registration

import dev.rm20.thankmasvault.ThankmasVault
import dev.rm20.thankmasvault.economy.WalletComponent
import dev.rm20.thankmasvault.economy.WalletComponentCodec
import dev.rm20.thankmasvault.fishing.PlayerRodProgressionComponent
import dev.rm20.thankmasvault.fishing.PlayerRodProgressionComponentCodec
import dev.rm20.thankmasvault.npc.NpcCameraGazeSystem
import dev.rm20.thankmasvault.npc.NpcNameplateSystem
import dev.rm20.thankmasvault.npc.player.NpcAppearanceSystem
import dev.rm20.thankmasvault.npc.player.NpcLoadSystem
import dev.rm20.thankmasvault.npc.player.NpcStoreSystem
import dev.rm20.thankmasvault.npc.player.PlayerFoundNpcs
import dev.rm20.thankmasvault.npc.player.PlayerNpcComponent
import dev.rm20.thankmasvault.npc.player.PlayerNpcComponentCodec
import dev.rm20.thankmasvault.npc.VaultNpcComponent
import dev.rm20.thankmasvault.npc.VaultNpcComponentCodec
import dev.rm20.thankmasvault.npc.player.NpcPoseMaintenanceSystem
import dev.rm20.thankmasvault.weapon.PlayerWeaponLoadoutComponent
import dev.rm20.thankmasvault.weapon.PlayerWeaponLoadoutComponentCodec

object ComponentRegister {
    fun registerComponents(plugin: ThankmasVault) {
        val registry = plugin.entityStoreRegistry

        WalletComponent.componentType = registry.registerComponent(
            WalletComponent::class.java, "thanksmasvault:wallet", WalletComponentCodec
        )

        VaultNpcComponent.componentType = registry.registerComponent(
            VaultNpcComponent::class.java, "thanksmasvault:shop", VaultNpcComponentCodec
        )

        PlayerNpcComponent.componentType = registry.registerComponent(
            PlayerNpcComponent::class.java, "thanksmasvault:playernpc", PlayerNpcComponentCodec
        )

        PlayerRodProgressionComponent.componentType = registry.registerComponent(
            PlayerRodProgressionComponent::class.java, "thankmasvault:rod_progression", PlayerRodProgressionComponentCodec
        )

        PlayerFoundNpcs.componentType = registry.registerComponent(
            PlayerFoundNpcs::class.java, "thankmasvault:found_npcs", PlayerFoundNpcs.CODEC
        )

        PlayerWeaponLoadoutComponent.componentType = registry.registerComponent(
            PlayerWeaponLoadoutComponent::class.java, "thankmasvault:weapon_loadout", PlayerWeaponLoadoutComponentCodec
        )

        registry.registerSystem(NpcLoadSystem())
        registry.registerSystem(NpcStoreSystem())
        registry.registerSystem(NpcAppearanceSystem())
        registry.registerSystem(NpcPoseMaintenanceSystem())
        registry.registerSystem(NpcCameraGazeSystem())
        registry.registerSystem(NpcNameplateSystem())
    }
}
