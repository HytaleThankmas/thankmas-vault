package dev.rm20.thankmasvault.registration

import dev.rm20.thankmasvault.ThankmasVault
import dev.rm20.thankmasvault.commands.*

object CommandRegister {

    fun registerCommands(plugin: ThankmasVault) {
        val commandRegistry = plugin.commandRegistry
        commandRegistry.registerCommand(BalanceCommand())
        commandRegistry.registerCommand(AdminEconomyCommand())
        commandRegistry.registerCommand(AttachShopCommand())
        commandRegistry.registerCommand(RemoveShopCommand())
        commandRegistry.registerCommand(SpawnPlayerNpcCommand())
        commandRegistry.registerCommand(SpawnStatueCommand())
        commandRegistry.registerCommand(SetNpcModelCommand())
        commandRegistry.registerCommand(RodUpgradeCommand())
        commandRegistry.registerCommand(RespawnPlayerNpcsCommand())
        commandRegistry.registerCommand(RespawnStatuesCommand())
        commandRegistry.registerCommand(RotateStatueCommand())
        commandRegistry.registerCommand(PlayerNpcsCommand())
        commandRegistry.registerCommand(NpcListCommand())
    }
}
