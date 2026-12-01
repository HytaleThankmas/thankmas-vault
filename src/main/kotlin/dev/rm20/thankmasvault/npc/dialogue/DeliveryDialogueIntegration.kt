package dev.rm20.thankmasvault.npc.dialogue

import acorn.thankmasdelivery.ThankmasDeliveryPlugin
import acorn.thankmasdelivery.service.DeliveryService
import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.server.core.Message
import com.hypixel.hytale.server.core.entity.entities.Player
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import dev.rm20.thankmasvault.assets.NpcAsset
import dev.rm20.thankmasvault.economy.EconomyAPI
import dev.rm20.thankmasvault.npc.VaultNpcComponent
import dev.rm20.thankmasvault.utils.CameraUtil.setFixedCameraFromPoint

object DeliveryDialogueIntegration {

    const val DEFAULT_DIALOGUE_ID = "Delivery_Dispatcher"
    const val ACTION_OPEN = "delivery:open"
    const val ACTION_INSPECT = "delivery:inspect"
    const val ACTION_STOP = "delivery:stop"

    fun registerActions() {
        DialogueActionRegistry.register(ACTION_OPEN, keepCamera = false) { playerRef, npcRef, _ ->
            val service = ThankmasDeliveryPlugin.get()?.deliveryService() ?: return@register
            service.openDispatcherOffers(playerRef, npcRef)
        }

        DialogueActionRegistry.register(ACTION_INSPECT, keepCamera = false) { playerRef, _, _ ->
            val service = ThankmasDeliveryPlugin.get()?.deliveryService() ?: return@register
            val ref = playerRef.reference ?: return@register
            if (!ref.isValid) return@register
            service.openActiveDeliveryPage(ref.store, ref, playerRef)
        }

        DialogueActionRegistry.register(ACTION_STOP, keepCamera = false) { playerRef, _, _ ->
            val service = ThankmasDeliveryPlugin.get()?.deliveryService() ?: return@register
            service.stop(playerRef)
        }
    }

    fun registerDispatcherHandler() {
        val service = ThankmasDeliveryPlugin.get()?.deliveryService() ?: return
        service.setDispatcherDialogueHandler { player, npc, npcName, greeting, hasActiveParcel, canOffer, unavailableReason ->
            openDispatcherDialogue(player, npc, npcName, greeting, hasActiveParcel, canOffer, unavailableReason)
        }
        service.setCoinDepositor(EconomyAPI::deposit)
    }

    private fun openDispatcherDialogue(
        playerRef: PlayerRef,
        npcRef: Ref<EntityStore>,
        npcName: String,
        greeting: String,
        hasActiveParcel: Boolean,
        canOffer: Boolean,
        unavailableReason: String?
    ) {
        val ref = playerRef.reference ?: return
        if (!ref.isValid) return
        val store = ref.store
        val player = store.getComponent(ref, Player.getComponentType()) ?: return

        val vaultNpc = npcRef.store.getComponent(npcRef, VaultNpcComponent.componentType)
        val dialogueId = vaultNpc?.dialogueId?.takeIf { it.isNotBlank() } ?: DEFAULT_DIALOGUE_ID
        val assetDialogue = NpcAsset.getById(dialogueId)?.dialogue
            ?: NpcAsset.getById(DEFAULT_DIALOGUE_ID)?.dialogue

        if (assetDialogue == null) {
            playerRef.sendMessage(Message.raw("$npcName: $greeting"))
            if (!hasActiveParcel && canOffer) {
                ThankmasDeliveryPlugin.get()?.deliveryService()?.openDispatcherOffers(playerRef, npcRef)
            } else if (!hasActiveParcel && !unavailableReason.isNullOrBlank()) {
                playerRef.sendMessage(Message.raw(unavailableReason))
            }
            return
        }

        val startNode = if (hasActiveParcel && assetDialogue.nodes.containsKey("active")) {
            "active"
        } else {
            assetDialogue.startNode.ifBlank { "start" }
        }
        val dialogue = Dialogue(startNode = startNode, nodes = assetDialogue.nodes)

        val pointId = vaultNpc?.pointId.orEmpty()
        val displayName = vaultNpc?.displayName?.takeIf { it.isNotBlank() } ?: npcName

        if (pointId.isNotBlank()) {
            setFixedCameraFromPoint(playerRef, pointId, npcRef = npcRef)
        }

        val page = DialoguePage(playerRef, npcRef, dialogue, displayName)
        player.pageManager.openCustomPage(ref, store, page)
    }
}
