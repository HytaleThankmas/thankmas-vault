package dev.rm20.thankmasvault.npc.shop

import com.hypixel.hytale.codec.Codec
import com.hypixel.hytale.codec.KeyedCodec
import com.hypixel.hytale.codec.builder.BuilderCodec
import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.protocol.packets.interface_.CustomPage
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType
import com.hypixel.hytale.server.core.Message
import com.hypixel.hytale.server.core.entity.ItemUtils
import com.hypixel.hytale.server.core.entity.entities.Player
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage
import com.hypixel.hytale.server.core.inventory.InventoryComponent
import com.hypixel.hytale.server.core.inventory.ItemStack
import com.hypixel.hytale.server.core.inventory.container.ItemContainer
import com.hypixel.hytale.server.core.ui.Anchor
import com.hypixel.hytale.server.core.ui.Value
import com.hypixel.hytale.server.core.ui.builder.EventData
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import com.melodicalbuild.clothier.impl.player.PlayerClothierComponent
import dev.rm20.thankmasvault.assets.ShopItemAsset
import dev.rm20.thankmasvault.assets.VaultShopAsset
import dev.rm20.thankmasvault.economy.EconomyAPI
import dev.rm20.thankmasvault.npc.VaultNpcComponent
import dev.rm20.thankmasvault.npc.player.PlayerFoundNpcs
import dev.rm20.thankmasvault.npc.player.PlayerNpcAPI
import dev.rm20.thankmasvault.npc.shop.shopKepper.voiceline.voicelineInfo
import dev.rm20.thankmasvault.utils.CameraUtil
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import javax.annotation.Nonnull

// TODO: Make the ui similar to warframe's shop so npc on the right with shop on the left

class ShopPage(
    playerRef: PlayerRef, val vaultShopAsset: VaultShopAsset, val NPCRef: Ref<EntityStore>? =null, val voiceLine: voicelineInfo? = null,
) : InteractiveCustomUIPage<ShopPage.ShopEventData>(
    playerRef, CustomPageLifetime.CanDismissOrCloseThroughInteraction, ShopEventData.CODEC
) {
    private var displayedItems: List<ShopItemAsset> = emptyList()
    private var isDismissed = false
    private var hasScheduledSubtitleHide = false
    private var currentHoveredSelector: String? = null
    private var NPCname: String? = null

    private fun getRequiredNpcDisplayName(reqNpc: String): String {
        val norm = PlayerFoundNpcs.normalize(reqNpc)
        return PlayerNpcAPI.getAllPlayerNpcs()
            .firstOrNull { PlayerFoundNpcs.normalize(it.name) == norm }
            ?.getEffectiveDisplayName() ?: reqNpc
    }

    private fun computeDisplayedItems(ref: Ref<EntityStore>, store: Store<EntityStore>): List<ShopItemAsset> {
        val itemsMap = linkedMapOf<String, ShopItemAsset>()

        for (item in vaultShopAsset.getShopItems()) {
            itemsMap[item.id.lowercase()] = item
        }

        // Extra items from quests
        val extraQuestItemIds = ShopItemRegistry.getQuestShopItems(playerRef, vaultShopAsset.id)
        for (itemId in extraQuestItemIds) {
            val asset = ShopItemAsset.getById(itemId)
            if (asset != null) {
                itemsMap[asset.id.lowercase()] = asset
            }
        }

        val completedQuestIds = ShopItemRegistry.getCompletedQuestIds(playerRef)
        if (completedQuestIds.isNotEmpty()) {
            for (asset in ShopItemAsset.getAll()) {
                val targetShop = asset.shopId
                if (!targetShop.isNullOrBlank() && targetShop.equals(vaultShopAsset.id, ignoreCase = true)) {
                    val reqQuest = asset.requiredCompletedQuest
                    if (!reqQuest.isNullOrBlank() && completedQuestIds.any { it.equals(reqQuest, ignoreCase = true) }) {
                        itemsMap[asset.id.lowercase()] = asset
                    }
                }
            }
        }

        // filter items:
        val visibleItems = itemsMap.values.filter { item ->
            val reqQuest = item.requiredCompletedQuest
            if (!reqQuest.isNullOrBlank() && !ShopItemRegistry.isQuestCompleted(playerRef, reqQuest)) {
                return@filter false
            }

            true
        }

        // sort items
        val (questItems, regularItems) = visibleItems.partition { item ->
            val isExplicitQuest = !item.requiredCompletedQuest.isNullOrBlank() &&
                    ShopItemRegistry.isQuestCompleted(playerRef, item.requiredCompletedQuest!!)
            val isDynamicQuest = extraQuestItemIds.any { it.equals(item.id, ignoreCase = true) }
            isExplicitQuest || isDynamicQuest
        }

        return questItems + regularItems
    }

    override fun build(
        @Nonnull ref: Ref<EntityStore>,
        @Nonnull commandBuilder: UICommandBuilder,
        @Nonnull eventBuilder: UIEventBuilder,
        @Nonnull store: Store<EntityStore>
    ) {
        commandBuilder.append("Shop/ShopPage.ui")

        if (voiceLine != null && !isDismissed) {
            commandBuilder.append("#Subtitle", "Shop/ShopSubtitle.ui")

            NPCname = NPCRef?.let { store.getComponent(it, VaultNpcComponent.componentType) }?.displayName

            if (NPCname.isNullOrBlank())
            {
                commandBuilder.set("#ShopkeeperName.Text", "[${NPCname}]: ")
            }

            commandBuilder.set("#ShopkeeperSubtitleText.Text", "\"${voiceLine.subtitle}\"")
            if (!hasScheduledSubtitleHide) {
                hasScheduledSubtitleHide = true
                scheduleSubtitleHide(voiceLine.durationMs.toLong())
            }
        }

        val title = vaultShopAsset.getDisplayName()
        commandBuilder.set("#ShopTitle.Text", title)
        val balance = EconomyAPI.getBalance(ref, store)
        commandBuilder.set("#PlayerBalance.Text", "$balance Coins")
        commandBuilder.clear("#ItemsGrid")

        val clothier = runCatching { store.ensureAndGetComponent(ref, PlayerClothierComponent.getComponentType()) }.getOrNull()

        displayedItems = computeDisplayedItems(ref, store)
        val items = displayedItems
        val firstItem = items.firstOrNull()
        if (firstItem != null && currentHoveredSelector == null) {
            updateItemInfoPreview(commandBuilder, firstItem, clothier, store)
        }

        for (i in items.indices) {
            val item = items[i]
            val selector = "#ItemsGrid[$i]"
            val name = item.resolveName()
            val isOwned = item.isCosmetic && clothier?.isUnlocked(item.resolvedCosmeticId) == true
            val reqNpc = item.getEffectiveRequiredPlayerNpc()
            val isLockedByNpc = reqNpc != null && !PlayerNpcAPI.hasInteracted(playerRef, store, reqNpc)
            val npcDisplayName = if (isLockedByNpc) getRequiredNpcDisplayName(reqNpc) else null

            if (currentHoveredSelector == selector) {
                updateItemInfoPreview(commandBuilder, item, clothier, store)
            }
            commandBuilder.append("#ItemsGrid", "Shop/ShopItemCard.ui")

            if (item.isCosmetic) {
                commandBuilder.set("$selector #ItemIcon.Visible", false)
                commandBuilder.set("$selector #CosmeticIcon.Visible", true)
                val iconPath = item.resolveIconPath()
                if (iconPath != null) {
                    commandBuilder.set("$selector #CosmeticIcon.AssetPath", iconPath)
                }
                commandBuilder.set("$selector #ItemQuantity.Text", "")
            } else {
                commandBuilder.set("$selector #ItemIcon.Visible", true)
                commandBuilder.set("$selector #CosmeticIcon.Visible", false)
                commandBuilder.set("$selector #ItemIcon.ItemId", item.effectiveItemId)
                val qty = item.quantity
                commandBuilder.set("$selector #ItemQuantity.Text", if (qty > 1) qty.toString() else "")
            }

            commandBuilder.set("$selector #ItemName.Text", name)

            if (isOwned) {
                commandBuilder.set("$selector #ItemCost.Text", "Unlocked")
                commandBuilder.set("$selector #ItemCost.Style.TextColor", "#81c784")
                commandBuilder.set("$selector #BuyButton.Disabled", true)
            } else if (isLockedByNpc) {
                commandBuilder.set("$selector #ItemCost.Text", "find $npcDisplayName first")
                commandBuilder.set("$selector #ItemCost.Style.TextColor", "#e57373")
                commandBuilder.set("$selector #BuyButton.Disabled", true)
                commandBuilder.set("$selector #CardBorder.Background", "#0e1620")
            } else {
                val effectiveCost = item.getPrice(vaultShopAsset)
                val canAfford = balance >= effectiveCost
                commandBuilder.set("$selector #ItemCost.Text", "$effectiveCost Coins")
                val costColor = if (canAfford) "#a0c8e0" else "#e57373"
                commandBuilder.set("$selector #ItemCost.Style.TextColor", costColor)
                commandBuilder.set("$selector #BuyButton.Disabled", !canAfford)
            }

            eventBuilder.addEventBinding(
                CustomUIEventBindingType.Activating,
                "$selector #BuyButton",
                EventData(mapOf(
                    ShopEventData.ITEM_INDEX to i.toString(),
                    ShopEventData.ACTION to "buy",
                    ShopEventData.SELECTOR to selector
                )),
                false
            )

            eventBuilder.addEventBinding(
                CustomUIEventBindingType.MouseEntered,
                "$selector #BuyButton",
                EventData(mapOf(
                    ShopEventData.ITEM_INDEX to i.toString(),
                    ShopEventData.ACTION to "hover_enter",
                    ShopEventData.SELECTOR to selector
                )),
                false
            )

            eventBuilder.addEventBinding(
                CustomUIEventBindingType.MouseExited,
                "$selector #BuyButton",
                EventData(mapOf(
                    ShopEventData.ITEM_INDEX to i.toString(),
                    ShopEventData.ACTION to "hover_exit",
                    ShopEventData.SELECTOR to selector
                )),
                false
            )
        }
    }

    private fun updateItemInfoPreview(
        commandBuilder: UICommandBuilder,
        item: ShopItemAsset,
        clothier: PlayerClothierComponent?,
        store: Store<EntityStore>? = null
    ) {
        val name = item.resolveName()
        val isOwned = item.isCosmetic && clothier?.isUnlocked(item.resolvedCosmeticId) == true
        val reqNpc = item.getEffectiveRequiredPlayerNpc()
        val isLockedByNpc = reqNpc != null && (store == null || !PlayerNpcAPI.hasInteracted(playerRef, store, reqNpc))

        if (item.isCosmetic) {
            commandBuilder.set("#ItemInfoContainer #ItemIcon.Visible", false)
            commandBuilder.set("#ItemInfoContainer #CosmeticIcon.Visible", true)
            val iconPath = item.resolveIconPath()
            if (iconPath != null) {
                commandBuilder.set("#ItemInfoContainer #CosmeticIcon.AssetPath", iconPath)
            }
        } else {
            commandBuilder.set("#ItemInfoContainer #ItemIcon.Visible", true)
            commandBuilder.set("#ItemInfoContainer #CosmeticIcon.Visible", false)
            commandBuilder.set("#ItemInfoContainer #ItemIcon.ItemId", item.effectiveItemId)
        }

        commandBuilder.set("#ItemInfoContainer #ItemName.Text", name)
        if (isOwned) {
            commandBuilder.set("#ItemInfoContainer #ItemCost.Text", "Unlocked")
            commandBuilder.set("#ItemInfoContainer #ItemCost.Style.TextColor", "#81c784")
            commandBuilder.set("#ItemInfoContainer #ItemDescription.Text", item.resolveDescription())
        } else if (isLockedByNpc) {
            val npcDisplayName = getRequiredNpcDisplayName(reqNpc)
            commandBuilder.set("#ItemInfoContainer #ItemCost.Text", "find $npcDisplayName first")
            commandBuilder.set("#ItemInfoContainer #ItemCost.Style.TextColor", "#e57373")
            val baseDesc = item.resolveDescription()
            val lockNotice = "Locked: You must find and speak with $npcDisplayName first to buy this plushie!"
            val fullDesc = if (baseDesc.isNotBlank()) "$lockNotice\n\n$baseDesc" else lockNotice
            commandBuilder.set("#ItemInfoContainer #ItemDescription.Text", fullDesc)
        } else {
            val effectiveCost = item.getPrice(vaultShopAsset)
            commandBuilder.set("#ItemInfoContainer #ItemCost.Text", "$effectiveCost Coins")
            commandBuilder.set("#ItemInfoContainer #ItemCost.Style.TextColor", "#f0c040")
            commandBuilder.set("#ItemInfoContainer #ItemDescription.Text", item.resolveDescription())
        }
    }

    override fun handleDataEvent(@Nonnull ref: Ref<EntityStore>, @Nonnull store: Store<EntityStore>, @Nonnull data: ShopEventData) {
        if (isDismissed) return

        val index = data.itemIndex
        if (index < 0 || index >= displayedItems.size) return
        val item = displayedItems[index]

        when (data.action) {
            "buy" -> handlePurchase(ref, store, item)
            "hover_enter" -> handleMouseEnter(ref, store, data)
            "hover_exit" -> handleMouseExit(ref, store, data)
        }
    }

    private fun handlePurchase(ref: Ref<EntityStore>, store: Store<EntityStore>, item: ShopItemAsset) {
        val playerEntityRef = playerRef.reference ?: return

        val reqNpc = item.getEffectiveRequiredPlayerNpc()
        if (reqNpc != null && !PlayerNpcAPI.hasInteracted(playerRef, store, reqNpc)) {
            val npcDisplayName = getRequiredNpcDisplayName(reqNpc)
            playerRef.sendMessage(Message.raw("You must find $npcDisplayName first!").color("#FF5555"))
            return
        }

        val balance = EconomyAPI.getBalance(ref, store)
        val effectiveCost = item.getPrice(vaultShopAsset)
        if (balance < effectiveCost) {
            playerRef.sendMessage(Message.raw("You cannot afford this item!"))
            return
        }

        if (item.isCosmetic) {
            val cosmeticId = item.resolvedCosmeticId
            val clothier = runCatching { store.ensureAndGetComponent(ref, PlayerClothierComponent.getComponentType()) }.getOrNull()
            if (clothier == null) {
                playerRef.sendMessage(Message.raw("Clothier plugin is not available!"))
                return
            }

            if (clothier.isUnlocked(cosmeticId)) {
                playerRef.sendMessage(Message.raw("You already own this cosmetic!"))
                return
            }

            if (!EconomyAPI.withdraw(ref, store, effectiveCost)) {
                playerRef.sendMessage(Message.raw("Transaction failed"))
                return
            }

            val unlocked = clothier.unlockCosmetic(cosmeticId)
            val cosmeticName = item.resolveName()
            if (unlocked) {
                playerRef.sendMessage(Message.raw("Unlocked cosmetic: $cosmeticName! Open /clothier to equip it."))
            } else {
                playerRef.sendMessage(Message.raw("Unlocked cosmetic: $cosmeticName."))
            }

            refreshUI(ref, store)
            return
        }

        val combinedInventory: ItemContainer = InventoryComponent.getCombined(
            store, playerEntityRef, *InventoryComponent.HOTBAR_FIRST
        )
        val stack = ItemStack(item.effectiveItemId, item.quantity)

        // full inv
        if (!combinedInventory.canAddItemStack(stack)) {
            playerRef.sendMessage(Message.raw("Your inventory is full!"))
            return
        }

        // Failure with Economy
        if (!EconomyAPI.withdraw(ref, store, effectiveCost)) {
            playerRef.sendMessage(Message.raw("Transaction failed"))
            return
        }

        val transaction = combinedInventory.addItemStack(stack)
        val remainder = transaction.remainder
        if (remainder != null && !remainder.isEmpty) {
            val addedQty = stack.quantity - remainder.quantity
            if (addedQty > 0) {
                val notifyStack = stack.withQuantity(addedQty) ?: stack
                Player.notifyPickupItem(playerEntityRef, notifyStack, null, store)
            }
            ItemUtils.dropItem(playerEntityRef, remainder, store)
        } else {
            Player.notifyPickupItem(playerEntityRef, stack, null, store)
        }

        refreshUI(ref, store)
    }

    private fun handleMouseEnter(@Nonnull ref: Ref<EntityStore>, @Nonnull store: Store<EntityStore>, @Nonnull data: ShopEventData)
    {
        if (isDismissed || !data.selector.startsWith("#ItemsGrid")) return
        val commandBuilder = UICommandBuilder()
        val item = displayedItems.getOrNull(data.itemIndex) ?: return
        val clothier = runCatching { store.ensureAndGetComponent(ref, PlayerClothierComponent.getComponentType()) }.getOrNull()

        if (currentHoveredSelector != null && currentHoveredSelector != data.selector) {
            commandBuilder.set("$currentHoveredSelector #CardBorder.Background", "#14202c")
            commandBuilder.setObject("$currentHoveredSelector #CardBorder.Anchor", DEFAULT_CARD_ANCHOR)
        }
        currentHoveredSelector = data.selector

        updateItemInfoPreview(commandBuilder, item, clothier, store)

        // move button slightly to the right
        if (data.selector.isNotEmpty()) {
            commandBuilder.set("${data.selector} #CardBorder.Background", "#24394e")
            commandBuilder.setObject("${data.selector} #CardBorder.Anchor", HOVERED_CARD_ANCHOR)
        }

        sendUpdate(commandBuilder, false)
    }

    override fun sendUpdate(commandBuilder: UICommandBuilder?, clear: Boolean) {
        sendUpdate(commandBuilder, null, clear)
    }

    private fun handleMouseExit(@Nonnull ref: Ref<EntityStore>, @Nonnull store: Store<EntityStore>, @Nonnull data: ShopEventData)
    {
        if (isDismissed || !data.selector.startsWith("#ItemsGrid")) return
        val commandBuilder = UICommandBuilder()

        // reset button
        if (data.selector.isNotEmpty()) {
            commandBuilder.set("${data.selector} #CardBorder.Background", "#14202c")
            commandBuilder.setObject("${data.selector} #CardBorder.Anchor", DEFAULT_CARD_ANCHOR)
        }
        if (currentHoveredSelector == data.selector) {
            currentHoveredSelector = null
        }

        sendUpdate(commandBuilder, false)
    }

    override fun sendUpdate(commandBuilder: UICommandBuilder?, eventBuilder: UIEventBuilder?, clear: Boolean) {
        if (isDismissed) return
        val ref = playerRef.reference ?: return
        val store = ref.store
        val world = store.externalData.world

        world.execute {
            if (!ref.isValid || isDismissed) return@execute
            val playerComponent = store.getComponent(ref, Player.getComponentType()) ?: return@execute
            if (playerComponent.pageManager.customPage !== this) return@execute

            playerComponent.pageManager.updateLegacyCustomPage(
                CustomPage(
                    javaClass.name, false, clear, lifetime,
                    commandBuilder?.commands ?: UICommandBuilder.EMPTY_COMMAND_ARRAY,
                    eventBuilder?.events ?: UIEventBuilder.EMPTY_EVENT_BINDING_ARRAY
                )
            )
        }
    }

    private fun refreshUI(@Nonnull ref: Ref<EntityStore>, @Nonnull store: Store<EntityStore>) {
        val commandBuilder = UICommandBuilder()
        val eventBuilder = UIEventBuilder()
        build(ref, commandBuilder, eventBuilder, store)
        sendUpdate(commandBuilder, eventBuilder, true)
    }

    class ShopEventData {
        var itemIndex: Int = -1
        var action: String = ""
        var selector: String = ""

        companion object {
            const val ITEM_INDEX = "ItemIndex"
            const val ACTION = "Action"
            const val SELECTOR = "Selector"

            @JvmField
            val CODEC: BuilderCodec<ShopEventData> = BuilderCodec.builder(ShopEventData::class.java, ::ShopEventData)
                .append(KeyedCodec(ITEM_INDEX, Codec.STRING),
                    { data, s -> data.itemIndex = s?.toIntOrNull() ?: -1
                }, { data -> data.itemIndex.toString() }).add()

                .append(KeyedCodec(ACTION, Codec.STRING),
                    { data, s -> data.action = s ?: ""
                }, { data -> data.action }).add()

                .append(KeyedCodec(SELECTOR, Codec.STRING),
                    { data, s -> data.selector = s ?: ""
                    }, { data -> data.selector }).add()
                .build()

        }
    }

    private fun scheduleSubtitleHide(durationMs: Long) {
        CompletableFuture.delayedExecutor(durationMs, TimeUnit.MILLISECONDS).execute {
            if (!isDismissed) {
                val commandBuilder = UICommandBuilder()
                commandBuilder.set("#ShopkeeperSubtitleContainer.Visible", false)
                sendUpdate(commandBuilder, false)
            }
        }
    }


    override fun onDismiss(ref: Ref<EntityStore>, store: Store<EntityStore>) {
        super.onDismiss(ref, store)
        isDismissed = true
        // Resets camera back
        CameraUtil.resetCamera(playerRef)
    }

    companion object {

        private val HOVERED_CARD_ANCHOR = Anchor().apply {
            setLeft(Value.of(8))
            setRight(Value.of(0))
            setTop(Value.of(0))
            setBottom(Value.of(0))
        }

        private val DEFAULT_CARD_ANCHOR = Anchor().apply {
            setFull(Value.of(0))
        }
    }
}