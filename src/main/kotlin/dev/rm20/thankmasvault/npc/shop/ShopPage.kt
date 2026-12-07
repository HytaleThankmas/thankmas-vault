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
import com.hypixel.hytale.server.core.ui.builder.EventData
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import com.melodicalbuild.clothier.impl.player.PlayerClothierComponent
import dev.rm20.thankmasvault.ThankmasVault.Companion.recordWeaponEquipped
import dev.rm20.thankmasvault.ThankmasVault.Companion.recordWeaponUnlocked
import dev.rm20.thankmasvault.assets.ShopItemAsset
import dev.rm20.thankmasvault.assets.VaultShopAsset
import dev.rm20.thankmasvault.economy.EconomyAPI
import dev.rm20.thankmasvault.npc.VaultNpcComponent
import dev.rm20.thankmasvault.npc.player.PlayerFoundNpcs
import dev.rm20.thankmasvault.npc.player.PlayerNpcAPI
import dev.rm20.thankmasvault.npc.shop.shopKepper.voiceline.voicelineInfo
import dev.rm20.thankmasvault.utils.CameraUtil
import dev.rm20.thankmasvault.weapon.PlayerWeaponLoadoutComponent
import dev.rm20.thankmasvault.weapon.WeaponLoadoutService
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
    private var selectedIndex = 0
    private var NPCname: String? = null

    private fun getRequiredNpcDisplayName(reqNpc: String): String {
        val norm = PlayerFoundNpcs.normalize(reqNpc)
        return PlayerNpcAPI.getAllPlayerNpcs()
            .firstOrNull { PlayerFoundNpcs.normalize(it.name) == norm }
            ?.getEffectiveDisplayName() ?: reqNpc
    }

    private fun computeDisplayedItems(ref: Ref<EntityStore>, store: Store<EntityStore>): List<ShopItemAsset> {
        return computeDisplayedItems(playerRef, vaultShopAsset)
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
        commandBuilder.set("#PlayerBalance.Text", balance.toString())
        commandBuilder.clear("#ItemsGrid")

        val clothier = runCatching { store.ensureAndGetComponent(ref, PlayerClothierComponent.getComponentType()) }.getOrNull()
        val loadout = WeaponLoadoutService.getLoadout(ref, store)

        displayedItems = computeDisplayedItems(ref, store)
        val items = displayedItems
        selectedIndex = selectedIndex.coerceIn(0, maxOf(0, items.size - 1))
        commandBuilder.set("#ItemInfoContainer.Visible", items.isNotEmpty())

        eventBuilder.addEventBinding(
            CustomUIEventBindingType.Activating, "#Close",
            EventData.of(ShopEventData.ACTION, "close"), false
        )
        eventBuilder.addEventBinding(
            CustomUIEventBindingType.Activating, "#ItemInfoContainer #DetailBuy",
            EventData.of(ShopEventData.ACTION, "buy"), false
        )

        for (i in items.indices) {
            val item = items[i]
            val selector = "#ItemsGrid[$i]"
            val name = item.resolveName()
            val isWeapon = item.isWeaponItem
            val isWeaponUnlocked = isWeapon && loadout.isUnlocked(item.effectiveItemId)
            val isWeaponEquipped = isWeaponUnlocked && loadout.getEffectiveEquippedWeapon().equals(item.effectiveItemId, ignoreCase = true)
            val isOwned = item.isCosmetic && clothier?.isUnlocked(item.resolvedCosmeticId) == true
            val reqNpc = item.getEffectiveRequiredPlayerNpc()
            val isLockedByNpc = reqNpc != null && !PlayerNpcAPI.hasInteracted(playerRef, store, reqNpc)
            val npcDisplayName = if (isLockedByNpc) getRequiredNpcDisplayName(reqNpc) else null
            val isAtInvLimit = !isWeapon && isAtInventoryLimit(ref, store, item)

            commandBuilder.append("#ItemsGrid", "Shop/ShopItemCard.ui")
            if (i == selectedIndex) {
                commandBuilder.set("$selector #Selected.Visible", true)
                updateItemInfoPreview(commandBuilder, item, clothier, loadout, store, balance)
            }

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

            if (isWeaponEquipped) {
                commandBuilder.set("$selector #ItemCost.Text", "Equipped")
                commandBuilder.set("$selector #ItemCost.Style.TextColor", COLOR_OWNED)
            } else if (isWeaponUnlocked || isOwned) {
                commandBuilder.set("$selector #ItemCost.Text", "Unlocked")
                commandBuilder.set("$selector #ItemCost.Style.TextColor", COLOR_OWNED)
            } else if (isLockedByNpc) {
                commandBuilder.set("$selector #ItemCost.Text", "find $npcDisplayName first")
                commandBuilder.set("$selector #ItemCost.Style.TextColor", COLOR_BAD)
            } else if (isAtInvLimit) {
                commandBuilder.set("$selector #ItemCost.Text", "Max (${item.maxInInventory})")
                commandBuilder.set("$selector #ItemCost.Style.TextColor", COLOR_BAD)
            } else {
                val effectiveCost = item.getPrice(vaultShopAsset)
                commandBuilder.set("$selector #ItemCost.Text", "$effectiveCost Coins")
                commandBuilder.set("$selector #ItemCost.Style.TextColor", if (balance >= effectiveCost) COLOR_GOLD else COLOR_BAD)
            }

            eventBuilder.addEventBinding(
                CustomUIEventBindingType.Activating,
                "$selector #CardButton",
                EventData(mapOf(
                    ShopEventData.ITEM_INDEX to i.toString(),
                    ShopEventData.ACTION to "select",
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
        loadout: PlayerWeaponLoadoutComponent? = null,
        store: Store<EntityStore>? = null,
        balance: Int = 0
    ) {
        val name = item.resolveName()
        val isWeapon = item.isWeaponItem
        val isWeaponUnlocked = isWeapon && loadout?.isUnlocked(item.effectiveItemId) == true
        val isWeaponEquipped = isWeaponUnlocked && loadout.getEffectiveEquippedWeapon().equals(item.effectiveItemId, ignoreCase = true)
        val isOwned = item.isCosmetic && clothier?.isUnlocked(item.resolvedCosmeticId) == true
        val reqNpc = item.getEffectiveRequiredPlayerNpc()
        val isLockedByNpc = reqNpc != null && (store == null || !PlayerNpcAPI.hasInteracted(playerRef, store, reqNpc))
        val playerEntityRef = playerRef.reference
        val isAtInvLimit = !isWeapon && store != null && playerEntityRef != null && isAtInventoryLimit(playerEntityRef, store, item)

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

        val effectiveCost = item.getPrice(vaultShopAsset)
        commandBuilder.set("#ItemInfoContainer #ItemName.Text", name)
        commandBuilder.set("#ItemInfoContainer #ItemCost.Text", effectiveCost.toString())
        val baseDesc = item.resolveDescription()
        if (isLockedByNpc) {
            val lockNotice = "Locked: You must find and speak with ${getRequiredNpcDisplayName(reqNpc)} first to buy this plushie!"
            commandBuilder.set("#ItemInfoContainer #ItemDescription.Text", if (baseDesc.isNotBlank()) "$lockNotice\n\n$baseDesc" else lockNotice)
        } else if (isAtInvLimit) {
            val limitNotice = "Limit reached: You can only carry up to ${item.maxInInventory} of this item."
            commandBuilder.set("#ItemInfoContainer #ItemDescription.Text", if (baseDesc.isNotBlank()) "$limitNotice\n\n$baseDesc" else limitNotice)
        } else {
            commandBuilder.set("#ItemInfoContainer #ItemDescription.Text", baseDesc)
        }
        val (status, color) = when {
            isWeaponEquipped -> "Equipped" to COLOR_OWNED
            isWeaponUnlocked -> "Unlocked - Click to equip" to COLOR_OWNED
            isOwned -> "Unlocked" to COLOR_OWNED
            isLockedByNpc -> "find ${getRequiredNpcDisplayName(reqNpc)} first" to COLOR_BAD
            isAtInvLimit -> "Max (${item.maxInInventory}) in inventory" to COLOR_BAD
            balance >= effectiveCost -> "You can afford this" to COLOR_OWNED
            else -> "Not enough coins" to COLOR_BAD
        }
        val buttonText = when {
            isWeaponEquipped -> "EQUIPPED"
            isWeaponUnlocked -> "EQUIP"
            else -> "BUY"
        }
        commandBuilder.set("#ItemInfoContainer #ItemStatus.Text", status)
        commandBuilder.set("#ItemInfoContainer #ItemStatus.Style.TextColor", color)
        commandBuilder.set("#ItemInfoContainer #DetailBuy.Text", buttonText)
        commandBuilder.set(
            "#ItemInfoContainer #DetailBuy.Disabled",
            isWeaponEquipped || isOwned || (!isWeaponUnlocked && (isLockedByNpc || isAtInvLimit || balance < effectiveCost))
        )
    }

    override fun handleDataEvent(@Nonnull ref: Ref<EntityStore>, @Nonnull store: Store<EntityStore>, @Nonnull data: ShopEventData) {
        if (isDismissed) return

        when (data.action) {
            "close" -> close()
            "buy" -> displayedItems.getOrNull(selectedIndex)?.let { handlePurchase(ref, store, it) }
            "select" -> handleSelect(ref, store, data.itemIndex)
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

        if (item.isWeaponItem) {
            val weaponId = item.effectiveItemId
            val loadout = WeaponLoadoutService.getLoadout(ref, store)
            if (loadout.isUnlocked(weaponId)) {
                if (loadout.getEffectiveEquippedWeapon().equals(weaponId, ignoreCase = true)) {
                    playerRef.sendMessage(Message.raw("You already have ${item.resolveName()} equipped!"))
                    return
                }
                if (loadout.equipWeapon(weaponId)) {
                    recordWeaponEquipped(playerRef.uuid, weaponId)
                }
                WeaponLoadoutService.syncIfHoldingWeapon(playerEntityRef, store)
                playerRef.sendMessage(
                    Message.raw("Equipped weapon: ${item.resolveName()}! (Weapons are for quests only.)").color("#7FD08F")
                )
                refreshUI(ref, store)
                return
            }

            val balance = EconomyAPI.getBalance(ref, store)
            val effectiveCost = item.getPrice(vaultShopAsset)
            if (balance < effectiveCost) {
                playerRef.sendMessage(Message.raw("You cannot afford this item!"))
                return
            }

            if (!EconomyAPI.withdraw(ref, store, effectiveCost)) {
                playerRef.sendMessage(Message.raw("Transaction failed"))
                return
            }

            if (loadout.unlockWeapon(weaponId)) {
                recordWeaponUnlocked(playerRef.uuid, weaponId)
            }
            if (loadout.equipWeapon(weaponId)) {
                recordWeaponEquipped(playerRef.uuid, weaponId)
            }
            WeaponLoadoutService.syncIfHoldingWeapon(playerEntityRef, store)
            playerRef.sendMessage(
                Message.raw("Unlocked and equipped weapon: ${item.resolveName()}! (Weapons are for quests only and will be given near quest areas.)")
                    .color("#7FD08F")
            )
            refreshUI(ref, store)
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
        if (isAtInventoryLimit(playerEntityRef, store, item, combinedInventory)) {
            playerRef.sendMessage(Message.raw("You can only carry up to ${item.maxInInventory} of this item!").color("#FF5555"))
            return
        }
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

    private fun handleSelect(@Nonnull ref: Ref<EntityStore>, @Nonnull store: Store<EntityStore>, index: Int) {
        val item = displayedItems.getOrNull(index) ?: return
        val commandBuilder = UICommandBuilder()
        val clothier = runCatching { store.ensureAndGetComponent(ref, PlayerClothierComponent.getComponentType()) }.getOrNull()
        val loadout = WeaponLoadoutService.getLoadout(ref, store)

        commandBuilder.set("#ItemsGrid[$selectedIndex] #Selected.Visible", false)
        selectedIndex = index
        commandBuilder.set("#ItemsGrid[$index] #Selected.Visible", true)
        updateItemInfoPreview(commandBuilder, item, clothier, loadout, store, EconomyAPI.getBalance(ref, store))

        sendUpdate(commandBuilder, false)
    }

    override fun sendUpdate(commandBuilder: UICommandBuilder?, clear: Boolean) {
        sendUpdate(commandBuilder, null, clear)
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


    private fun countItemInInventory(
        ref: Ref<EntityStore>,
        store: Store<EntityStore>,
        itemId: String,
        inventory: ItemContainer? = null
    ): Int {
        if (itemId.isBlank()) return 0
        val container = inventory ?: InventoryComponent.getCombined(
            store, ref, *InventoryComponent.HOTBAR_FIRST
        )
        var total = 0
        val capacity = container.capacity.toInt()
        for (i in 0 until capacity) {
            val stack = container.getItemStack(i.toShort())
            if (stack != null && !stack.isEmpty && stack.itemId.equals(itemId, ignoreCase = true)) {
                total += stack.quantity
            }
        }
        return total
    }

    private fun isAtInventoryLimit(
        ref: Ref<EntityStore>,
        store: Store<EntityStore>,
        item: ShopItemAsset,
        inventory: ItemContainer? = null
    ): Boolean {
        if (item.isCosmetic) return false
        val limit = item.maxInInventory ?: return false
        if (limit <= 0 || item.effectiveItemId.isBlank()) return false
        return countItemInInventory(ref, store, item.effectiveItemId, inventory) + item.quantity > limit
    }

    override fun onDismiss(ref: Ref<EntityStore>, store: Store<EntityStore>) {
        super.onDismiss(ref, store)
        isDismissed = true
        // Resets camera back
        CameraUtil.resetCamera(playerRef)
    }

    companion object {
        private const val COLOR_OWNED = "#7FD08F"
        private const val COLOR_BAD = "#FF7B72"
        private const val COLOR_GOLD = "#FFE08A"

        private fun resolveShopItemAsset(itemId: String): ShopItemAsset? {
            if (itemId.isBlank()) return null
            ShopItemAsset.getById(itemId)?.let { return it }
            val all = ShopItemAsset.getAll()
            return all.firstOrNull { it.id.equals(itemId, ignoreCase = true) }
                ?: all.firstOrNull {
                    it.effectiveItemId.equals(itemId, ignoreCase = true) ||
                        it.resolvedCosmeticId.equals(itemId, ignoreCase = true)
                }
        }

        fun computeDisplayedItems(playerRef: PlayerRef, vaultShopAsset: VaultShopAsset): List<ShopItemAsset> {
            val itemsMap = linkedMapOf<String, ShopItemAsset>()

            for (item in vaultShopAsset.getShopItems()) {
                itemsMap[item.id.lowercase()] = item
            }

            // Extra items from quests
            val extraQuestItemIds = ShopItemRegistry.getQuestShopItems(playerRef, vaultShopAsset.id)
            for (itemId in extraQuestItemIds) {
                val asset = resolveShopItemAsset(itemId)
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
    }
}