package dev.rm20.thankmasvault.fishing

import com.hypixel.hytale.codec.Codec
import com.hypixel.hytale.codec.KeyedCodec
import com.hypixel.hytale.codec.builder.BuilderCodec
import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.protocol.packets.interface_.CustomPage
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType
import com.hypixel.hytale.server.core.Message
import com.hypixel.hytale.server.core.entity.entities.Player
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage
import com.hypixel.hytale.server.core.ui.builder.EventData
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import dev.rm20.thankmasvault.ThankmasVault.Companion.recordRodUnlocked
import dev.rm20.thankmasvault.assets.RodProgressionAsset
import dev.rm20.thankmasvault.assets.RodTierInfo
import dev.rm20.thankmasvault.economy.EconomyAPI
import dev.rm20.thankmasvault.utils.CameraUtil
import javax.annotation.Nonnull

class RodShopPage(
    playerRef: PlayerRef,
    val rodProgressionAsset: RodProgressionAsset,
    val npcRef: Ref<EntityStore>? = null
) : InteractiveCustomUIPage<RodShopPage.RodShopEventData>(
    playerRef, CustomPageLifetime.CanDismissOrCloseThroughInteraction, RodShopEventData.CODEC
) {
    private val tiers: Array<RodTierInfo> get() = rodProgressionAsset.tiers
    private var isDismissed = false
    private var selectedIndex = 0

    override fun build(
        @Nonnull ref: Ref<EntityStore>,
        @Nonnull commandBuilder: UICommandBuilder,
        @Nonnull eventBuilder: UIEventBuilder,
        @Nonnull store: Store<EntityStore>
    ) {
        commandBuilder.append("Shop/ShopPage.ui")

        val title = rodProgressionAsset.getDisplayName()
        commandBuilder.set("#ShopTitle.Text", title)

        val balance = EconomyAPI.getBalance(ref, store)
        commandBuilder.set("#PlayerBalance.Text", balance.toString())
        commandBuilder.clear("#ItemsGrid")

        val progression = FishingRodService.getProgression(ref, store)
        selectedIndex = selectedIndex.coerceIn(0, maxOf(0, tiers.size - 1))
        commandBuilder.set("#ItemInfoContainer.Visible", tiers.isNotEmpty())

        eventBuilder.addEventBinding(
            CustomUIEventBindingType.Activating, "#Close",
            EventData.of(RodShopEventData.ACTION, "close"), false
        )
        eventBuilder.addEventBinding(
            CustomUIEventBindingType.Activating, "#ItemInfoContainer #DetailBuy",
            EventData.of(RodShopEventData.ACTION, "buy"), false
        )

        for (i in tiers.indices) {
            val tier = tiers[i]
            val selector = "#ItemsGrid[$i]"
            val name = tier.resolveName()
            val isUnlocked = progression.isUnlocked(tier.itemId)
            val canUpgrade = !isUnlocked && (i == 0 || progression.isUnlocked(tiers[i - 1].itemId))
            val prevTierName = if (i > 0) tiers[i - 1].resolveName() else null

            commandBuilder.append("#ItemsGrid", "Shop/ShopItemCard.ui")
            if (i == selectedIndex) {
                commandBuilder.set("$selector #Selected.Visible", true)
                updateItemInfoPreview(commandBuilder, tier, isUnlocked, canUpgrade, prevTierName, balance)
            }

            commandBuilder.set("$selector #ItemIcon.Visible", true)
            commandBuilder.set("$selector #CosmeticIcon.Visible", false)
            commandBuilder.set("$selector #ItemIcon.ItemId", tier.itemId)
            commandBuilder.set("$selector #ItemQuantity.Text", "")
            commandBuilder.set("$selector #ItemName.Text", name)

            when {
                isUnlocked -> {
                    commandBuilder.set("$selector #ItemCost.Text", "Unlocked")
                    commandBuilder.set("$selector #ItemCost.Style.TextColor", COLOR_OWNED)
                }
                canUpgrade -> {
                    val cost = tier.cost
                    val canAfford = balance >= cost
                    commandBuilder.set("$selector #ItemCost.Text", "$cost Coins")
                    commandBuilder.set("$selector #ItemCost.Style.TextColor", if (canAfford) COLOR_GOLD else COLOR_BAD)
                }
                else -> {
                    commandBuilder.set("$selector #ItemCost.Text", "Locked")
                    commandBuilder.set("$selector #ItemCost.Style.TextColor", COLOR_BAD)
                }
            }

            eventBuilder.addEventBinding(
                CustomUIEventBindingType.Activating,
                "$selector #CardButton",
                EventData(mapOf(
                    RodShopEventData.ITEM_INDEX to i.toString(),
                    RodShopEventData.ACTION to "select",
                    RodShopEventData.SELECTOR to selector
                )),
                false
            )
        }
    }

    private fun updateItemInfoPreview(
        commandBuilder: UICommandBuilder,
        tier: RodTierInfo,
        isUnlocked: Boolean,
        canUpgrade: Boolean,
        prevTierName: String?,
        balance: Int
    ) {
        commandBuilder.set("#ItemInfoContainer #ItemIcon.Visible", true)
        commandBuilder.set("#ItemInfoContainer #CosmeticIcon.Visible", false)
        commandBuilder.set("#ItemInfoContainer #ItemIcon.ItemId", tier.itemId)
        commandBuilder.set("#ItemInfoContainer #ItemName.Text", tier.resolveName())
        commandBuilder.set("#ItemInfoContainer #ItemCost.Text", tier.cost.toString())
        commandBuilder.set("#ItemInfoContainer #ItemDescription.Text", tier.resolveDescription())

        val (status, color) = when {
            isUnlocked -> "Unlocked" to COLOR_OWNED
            !canUpgrade -> (if (prevTierName != null) "Locked (Requires $prevTierName)" else "Locked") to COLOR_BAD
            balance >= tier.cost -> "You can afford this" to COLOR_OWNED
            else -> "Not enough coins" to COLOR_BAD
        }
        commandBuilder.set("#ItemInfoContainer #ItemStatus.Text", status)
        commandBuilder.set("#ItemInfoContainer #ItemStatus.Style.TextColor", color)
        commandBuilder.set("#ItemInfoContainer #DetailBuy.Disabled", isUnlocked || !canUpgrade || balance < tier.cost)
    }

    override fun handleDataEvent(
        @Nonnull ref: Ref<EntityStore>,
        @Nonnull store: Store<EntityStore>,
        @Nonnull data: RodShopEventData
    ) {
        if (isDismissed) return

        when (data.action) {
            "close" -> close()
            "buy" -> tiers.getOrNull(selectedIndex)?.let { handlePurchase(ref, store, selectedIndex, it) }
            "select" -> handleSelect(ref, store, data.itemIndex)
        }
    }

    private fun handlePurchase(
        ref: Ref<EntityStore>,
        store: Store<EntityStore>,
        tierIndex: Int,
        tier: RodTierInfo
    ) {
        val progression = FishingRodService.getProgression(ref, store)

        if (progression.isUnlocked(tier.itemId)) {
            playerRef.sendMessage(Message.raw("You already own this fishing rod!"))
            return
        }

        if (tierIndex > 0 && !progression.isUnlocked(tiers[tierIndex - 1].itemId)) {
            val prevName = tiers[tierIndex - 1].resolveName()
            playerRef.sendMessage(Message.raw("You must unlock the $prevName first!"))
            return
        }

        val balance = EconomyAPI.getBalance(ref, store)
        if (balance < tier.cost) {
            playerRef.sendMessage(Message.raw("You cannot afford this rod upgrade!"))
            return
        }

        if (!EconomyAPI.withdraw(ref, store, tier.cost)) {
            playerRef.sendMessage(Message.raw("Transaction failed."))
            return
        }

        // Unlock this tier
        if (progression.unlockRod(tier.itemId)) {
            recordRodUnlocked(playerRef.uuid, tier.itemId)
        }

        // Give new rod and remove old / unauthorized rods
        FishingRodService.syncPlayerRods(ref, store, giveIfNone = true, rodProgressionAsset)

        playerRef.sendMessage(Message.raw("Upgraded fishing rod to ${tier.resolveName()}!"))

        refreshUI(ref, store)
    }

    private fun handleSelect(@Nonnull ref: Ref<EntityStore>, @Nonnull store: Store<EntityStore>, index: Int) {
        val tier = tiers.getOrNull(index) ?: return
        val commandBuilder = UICommandBuilder()
        val progression = FishingRodService.getProgression(ref, store)

        commandBuilder.set("#ItemsGrid[$selectedIndex] #Selected.Visible", false)
        selectedIndex = index
        commandBuilder.set("#ItemsGrid[$index] #Selected.Visible", true)

        val isUnlocked = progression.isUnlocked(tier.itemId)
        val canUpgrade = !isUnlocked && (index == 0 || progression.isUnlocked(tiers[index - 1].itemId))
        val prevTierName = if (index > 0) tiers[index - 1].resolveName() else null
        val balance = EconomyAPI.getBalance(ref, store)

        updateItemInfoPreview(commandBuilder, tier, isUnlocked, canUpgrade, prevTierName, balance)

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

    override fun onDismiss(ref: Ref<EntityStore>, store: Store<EntityStore>) {
        super.onDismiss(ref, store)
        isDismissed = true
        CameraUtil.resetCamera(playerRef)
    }

    class RodShopEventData {
        var itemIndex: Int = -1
        var action: String = ""
        var selector: String = ""

        companion object {
            const val ITEM_INDEX = "ItemIndex"
            const val ACTION = "Action"
            const val SELECTOR = "Selector"

            @JvmField
            val CODEC: BuilderCodec<RodShopEventData> = BuilderCodec.builder(RodShopEventData::class.java, ::RodShopEventData)
                .append(KeyedCodec(ITEM_INDEX, Codec.STRING),
                    { data, s -> data.itemIndex = s?.toIntOrNull() ?: -1 },
                    { data -> data.itemIndex.toString() }
                ).add()
                .append(KeyedCodec(ACTION, Codec.STRING),
                    { data, s -> data.action = s ?: "" },
                    { data -> data.action }
                ).add()
                .append(KeyedCodec(SELECTOR, Codec.STRING),
                    { data, s -> data.selector = s ?: "" },
                    { data -> data.selector }
                ).add()
                .build()
        }
    }

    companion object {
        private const val COLOR_OWNED = "#7FD08F"
        private const val COLOR_BAD = "#FF7B72"
        private const val COLOR_GOLD = "#FFE08A"
    }
}
