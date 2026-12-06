package dev.rm20.thankmasvault.weapon

import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.server.core.Message
import com.hypixel.hytale.server.core.entity.entities.Player
import com.hypixel.hytale.server.core.inventory.InventoryComponent
import com.hypixel.hytale.server.core.inventory.ItemStack
import com.hypixel.hytale.server.core.inventory.container.ItemContainer
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import dev.rm20.thankmasvault.assets.ShopItemAsset

object WeaponLoadoutService {

    const val DEFAULT_STARTING_WEAPON = "Weapon_Sword_Crude"

    fun getLoadout(playerEntityRef: Ref<EntityStore>, store: Store<EntityStore>): PlayerWeaponLoadoutComponent {
        var comp = store.getComponent(playerEntityRef, PlayerWeaponLoadoutComponent.componentType)
        if (comp == null) {
            comp = PlayerWeaponLoadoutComponent()
            store.externalData.world.execute {
                if (playerEntityRef.isValid) {
                    store.addComponent(playerEntityRef, PlayerWeaponLoadoutComponent.componentType, comp)
                }
            }
        }
        if (!comp.unlockedWeapons.any { it.equals(DEFAULT_STARTING_WEAPON, ignoreCase = true) }) {
            comp.unlockedWeapons = listOf(DEFAULT_STARTING_WEAPON) + comp.unlockedWeapons
        }
        if (comp.equippedWeaponId.isBlank() || !comp.isUnlocked(comp.equippedWeaponId)) {
            comp.equippedWeaponId = DEFAULT_STARTING_WEAPON
        }
        return comp
    }

    fun isWeaponItem(itemId: String?): Boolean {
        if (itemId.isNullOrBlank()) return false
        if (itemId.equals(DEFAULT_STARTING_WEAPON, ignoreCase = true)) return true

        if (ShopItemAsset.getById(itemId)?.isWeapon == true) return true
        return ShopItemAsset.getAll().any {
            it.isWeapon == true &&
                (it.id.equals(itemId, ignoreCase = true) || it.effectiveItemId.equals(itemId, ignoreCase = true))
        }
    }

    fun isLoadoutWeapon(itemId: String?, loadout: PlayerWeaponLoadoutComponent? = null): Boolean {
        if (itemId.isNullOrBlank()) return false
        if (itemId.equals(DEFAULT_STARTING_WEAPON, ignoreCase = true)) return true
        if (loadout != null && (loadout.isUnlocked(itemId) || loadout.equippedWeaponId.equals(itemId, ignoreCase = true))) {
            return true
        }
        return isWeaponItem(itemId)
    }

    fun syncPlayerWeapon(
        playerEntityRef: Ref<EntityStore>,
        store: Store<EntityStore>,
        shouldHaveWeapon: Boolean
    ) {
        if (!playerEntityRef.isValid) return
        val loadout = getLoadout(playerEntityRef, store)
        val targetWeaponId = loadout.getEffectiveEquippedWeapon()

        val combinedInventory: ItemContainer = InventoryComponent.getCombined(
            store, playerEntityRef, *InventoryComponent.HOTBAR_FIRST
        )

        var keptTargetWeapon = false
        val capacity = combinedInventory.capacity.toInt()
        for (slot in 0 until capacity) {
            val stack = combinedInventory.getItemStack(slot.toShort()) ?: continue
            if (stack.isEmpty) continue
            if (isLoadoutWeapon(stack.itemId, loadout)) {
                if (shouldHaveWeapon && stack.itemId.equals(targetWeaponId, ignoreCase = true) && !keptTargetWeapon) {
                    if (stack.quantity > 1) {
                        combinedInventory.removeItemStackFromSlot(slot.toShort(), stack.quantity - 1)
                    }
                    keptTargetWeapon = true
                } else {
                    combinedInventory.removeItemStackFromSlot(slot.toShort())
                }
            }
        }

        if (shouldHaveWeapon && !keptTargetWeapon) {
            val newWeapon = ItemStack(targetWeaponId, 1)
            val transaction = combinedInventory.addItemStack(newWeapon)
            val remainder = transaction.remainder
            if (remainder == null || remainder.isEmpty) {
                Player.notifyPickupItem(playerEntityRef, newWeapon, null, store)
                val playerRef = store.getComponent(playerEntityRef, PlayerRef.getComponentType())
                playerRef?.sendMessage(
                    Message.raw("Quest weapon equipped! (Weapons are for quests only and will be removed when you leave.)")
                        .color("#FFE08A")
                )
            }
        }
    }

    fun hasAnyLoadoutWeapon(playerEntityRef: Ref<EntityStore>, store: Store<EntityStore>): Boolean {
        if (!playerEntityRef.isValid) return false
        val loadout = store.getComponent(playerEntityRef, PlayerWeaponLoadoutComponent.componentType)
        val combinedInventory: ItemContainer = InventoryComponent.getCombined(
            store, playerEntityRef, *InventoryComponent.HOTBAR_FIRST
        )
        val capacity = combinedInventory.capacity.toInt()
        for (slot in 0 until capacity) {
            val stack = combinedInventory.getItemStack(slot.toShort()) ?: continue
            if (!stack.isEmpty && isLoadoutWeapon(stack.itemId, loadout)) {
                return true
            }
        }
        return false
    }

    fun syncIfHoldingWeapon(playerEntityRef: Ref<EntityStore>, store: Store<EntityStore>) {
        if (hasAnyLoadoutWeapon(playerEntityRef, store)) {
            syncPlayerWeapon(playerEntityRef, store, shouldHaveWeapon = true)
        }
    }
}
