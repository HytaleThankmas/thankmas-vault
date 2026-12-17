package dev.rm20.thankmasvault.npc.shop.fishing

import com.hypixel.hytale.protocol.packets.interface_.NotificationStyle
import com.hypixel.hytale.server.core.Message
import com.hypixel.hytale.server.core.command.system.CommandContext
import com.hypixel.hytale.server.core.entity.entities.Player
import com.hypixel.hytale.server.core.inventory.ItemStack
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.util.NotificationUtil
import dev.rm20.anglersalmanac.AnglersAlmanac
import dev.rm20.anglersalmanac.Inventory.FishBagComponent
import dev.rm20.anglersalmanac.Models.FishLootManager
import dev.rm20.thankmasvault.economy.EconomyAPI
import java.awt.Color
import java.util.*
import kotlin.math.roundToInt

object FishMarket {
    @JvmOverloads
    fun sellAllFish(player: Player, commandContext: CommandContext? = null) {
        val accessor = player.getReference()?.getStore() ?: return
        val fishBag = accessor.getComponent(player.getReference()!!, FishBagComponent.getComponentType()) ?: return

        val container = fishBag.getInventory()
        var totalEarned = 0
        var fishSold = 0

        for (i in 0..<container.capacity) {
            val stack = container.getItemStack(i.toShort())

            if (stack != null) {
                totalEarned += getFishValue(stack, stack.getQuantity())
                fishSold += stack.getQuantity()
            }
        }
        if(player.reference == null)
        {
            return
        }

        EconomyAPI.deposit(player.reference!!, accessor, totalEarned)

        if (commandContext == null) {
            if (fishSold > 0) {
                sendSaleNotification(player, totalEarned, fishSold)
            }
        } else {
            if (fishSold > 0) {
                commandContext.sendMessage(Message.raw("You sold $fishSold fish for $totalEarned coins!").color("#FFE08A"))
            } else {
                commandContext.sendMessage(Message.raw("Your fish bag is empty!"))
            }
        }

        container.clear()
    }

    fun sellFishAtSlot(player: Player, slot: Int): Boolean {
        val playerEntityRef = player.reference ?: return false
        val accessor = playerEntityRef.store
        val fishBag = accessor.getComponent(playerEntityRef, FishBagComponent.getComponentType()) ?: return false

        val container = fishBag.getInventory()
        if (slot !in 0 until container.capacity.toInt()) return false

        val stack = container.getItemStack(slot.toShort()) ?: return false
        if (stack.isEmpty) return false

        val qty = stack.getQuantity()
        val earned = getFishValue(stack, qty)

        // Bypass FishBagComponent's REMOVE SlotFilter.DENY when selling from the bag
        val transaction = container.removeItemStackFromSlot(slot.toShort(), false)
        if (!transaction.succeeded()) return false

        if (earned > 0) {
            EconomyAPI.deposit(playerEntityRef, accessor, earned)
        }
        if (qty > 0) {
            sendSaleNotification(player, earned, qty)
        }
        return true
    }

    private fun sendSaleNotification(player: Player, totalEarned: Int, fishSold: Int) {
        val playerEntityRef = player.reference ?: return
        val playerRefComponent = playerEntityRef.store.getComponent(playerEntityRef, PlayerRef.getComponentType()) ?: return
        val titleMessage = Message.join(Message.raw("You earned $totalEarned coins!"))
        titleMessage.color(Color.GREEN)
        val subtitleMessage = Message.translation("by selling $fishSold fish")
        try {
            NotificationUtil.sendNotification(
                playerRefComponent.packetHandler, titleMessage, subtitleMessage, NotificationStyle.Success
            )
        } catch (e: Exception) {
            AnglersAlmanac.LOGGER.atWarning()
                .log("Failed to send notification to " + playerRefComponent.username + ": " + e.message)
        }
    }

    fun getFishValue(itemStack: ItemStack, qty: Int = 1): Int {
        val fishData: FishLootManager = FishLootManager.getInternalFishData(itemStack.getItemId()) ?: return 0
        return (fishData.sellPrice * qty).roundToInt()


        // TODO: move to pre determined amount (need to add field to AA)
//        val clampedDiff = min(fishData.getMinigameStats().difficulty.toDouble(), 8.0)
//        val clampedStam = min(fishData.getMinigameStats().stamina.toDouble(), 200.0)
//
//        val normDiff = (clampedDiff / 8.0) * 100.0
//        val normStam = (clampedStam / 200.0) * 100.0
//        val combinedStats = (normDiff + normStam) / 2.0
//
//        val weightModifier: Double
//        if (fishData.getWeight() > 10.0) {
//            weightModifier = max(1.0 - (fishData.getWeight() / 500.0), 0.7)
//        } else {
//            weightModifier = max(1.0 - ((10.0 - fishData.getWeight()) / 20.0), 0.85)
//        }
//
//        val rarity = fishData.getRarity().lowercase(Locale.getDefault())
//
//        val rarityMultiplier = when (rarity) {
//            "junk" -> 0.5
//            "common" -> 1.0
//            "uncommon" -> 1.1
//            "rare" -> 1.2
//            "epic" -> 1.3
//            "legendary" -> 1.5
//            else -> 1.0
//        }
//        //AnglersAlmanac.LOGGER.atInfo().log((combinedStats * weightModifier * rarityMultiplier * qty).toString())
//        return (combinedStats * weightModifier * rarityMultiplier * qty).roundToInt()
    }
}
