package dev.rm20.thankmasvault.weapon

import com.hypixel.hytale.codec.builder.BuilderCodec
import com.hypixel.hytale.component.Component
import com.hypixel.hytale.component.ComponentType
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import gg.ginco.jellyparty.codec.annotations.SerialName
import gg.ginco.jellyparty.codec.annotations.SerializableObject

@SerializableObject
class PlayerWeaponLoadoutComponent : Component<EntityStore> {

    @SerialName("UnlockedWeapons")
    var unlockedWeapons: List<String> = listOf(WeaponLoadoutService.DEFAULT_STARTING_WEAPON)

    @SerialName("EquippedWeapon")
    var equippedWeaponId: String = WeaponLoadoutService.DEFAULT_STARTING_WEAPON

    fun isUnlocked(weaponId: String): Boolean {
        if (weaponId.equals(WeaponLoadoutService.DEFAULT_STARTING_WEAPON, ignoreCase = true)) {
            return true
        }
        return unlockedWeapons.any { it.equals(weaponId, ignoreCase = true) }
    }

    fun unlockWeapon(weaponId: String): Boolean {
        if (!isUnlocked(weaponId)) {
            unlockedWeapons = unlockedWeapons + weaponId
            return true
        }
        return false
    }

    fun equipWeapon(weaponId: String): Boolean {
        if (!isUnlocked(weaponId)) return false
        equippedWeaponId = weaponId
        return true
    }

    fun getEffectiveEquippedWeapon(): String {
        if (equippedWeaponId.isBlank() || !isUnlocked(equippedWeaponId)) {
            return WeaponLoadoutService.DEFAULT_STARTING_WEAPON
        }
        return equippedWeaponId
    }

    override fun clone(): Component<EntityStore> {
        val copy = PlayerWeaponLoadoutComponent()
        copy.unlockedWeapons = ArrayList(unlockedWeapons)
        copy.equippedWeaponId = equippedWeaponId
        return copy
    }

    companion object {
        @JvmStatic
        lateinit var componentType: ComponentType<EntityStore, PlayerWeaponLoadoutComponent>

        @JvmField
        val CODEC: BuilderCodec<PlayerWeaponLoadoutComponent> = PlayerWeaponLoadoutComponentCodec
    }
}
