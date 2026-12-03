package dev.rm20.thankmasvault.registration

import com.hypixel.hytale.server.core.entity.entities.Player
import dev.rm20.thankmasvault.npc.dialogue.DialogueActionRegistry
import dev.rm20.thankmasvault.npc.shop.fishing.FishBagUIHandler.openFishMarket
import dev.rm20.thankmasvault.npc.shop.shopKepper.ShopOpener.openShop
import dev.rm20.anglersalmanac.Inventory.FishBagUIHandler
import dev.rm20.thankmasvault.fishing.RodShopOpener
import dev.rm20.thankmasvault.npc.dialogue.DeliveryDialogueIntegration
import dev.rm20.thankmasvault.npc.player.PlayerNpcListPage

object DialogueActionsRegister {

    fun registerDialogueActions() {
        DialogueActionRegistry.register("openShop", keepCamera = true) { playerRef, npcRef, choice ->
            val shopId = choice.action?.substringAfter(":", "")?.trim()?.takeIf { it.isNotEmpty() }
            openShop(playerRef, npcRef, shopId)
        }

        DialogueActionRegistry.register("fishMarket", keepCamera = true) { playerRef, npcRef, _ ->
            if (playerRef.reference == null) return@register
            val player = playerRef.reference!!.store.getComponent(playerRef.reference!!, Player.getComponentType())
            if (player != null) openFishMarket(player, npcRef)
        }

        DialogueActionRegistry.register("fishbag", keepCamera = false) { playerRef, npcRef, _ ->
            if (playerRef.reference == null) return@register
            val player = playerRef.reference!!.store.getComponent(playerRef.reference!!, Player.getComponentType())
            FishBagUIHandler.openFishBag(player)
        }

        DialogueActionRegistry.register("rodUpgrade", keepCamera = true) { playerRef, npcRef, _ ->
            RodShopOpener.openRodShop(playerRef, npcRef)
        }

        DialogueActionRegistry.register("upgradeRod", keepCamera = true) { playerRef, npcRef, _ ->
            RodShopOpener.openRodShop(playerRef, npcRef)
        }

        DialogueActionRegistry.register("rodShop", keepCamera = true) { playerRef, npcRef, _ ->
            RodShopOpener.openRodShop(playerRef, npcRef)
        }

        DialogueActionRegistry.register("playerNpcList", keepCamera = false) { playerRef, _, _ ->
            val ref = playerRef.reference ?: return@register
            val player = ref.store.getComponent(ref, Player.getComponentType()) ?: return@register
            val page = PlayerNpcListPage(playerRef)
            player.pageManager.openCustomPage(ref, ref.store, page)
        }

        DeliveryDialogueIntegration.registerActions()
    }
}
