package dev.rm20.thankmasvault.storage

import com.melodic.thankmasnet.Db
import dev.rm20.thankmasvault.fishing.FishingRodService
import dev.rm20.thankmasvault.weapon.WeaponLoadoutService
import java.util.UUID
import java.util.concurrent.CompletableFuture

data class VaultPlayerData(
    val unlockedRods: List<String> = listOf(FishingRodService.DEFAULT_STARTING_ROD),
    val equippedWeapon: String = WeaponLoadoutService.DEFAULT_STARTING_WEAPON,
    val unlockedWeapons: List<String> = listOf(WeaponLoadoutService.DEFAULT_STARTING_WEAPON),
    val foundNpcs: List<String> = emptyList()
)

class VaultStore(private val db: Db) {
    companion object {
        const val MODULE = "thankmasvault"
        val MIGRATIONS = arrayOf("db/thankmasvault/V1__vault_tables.sql")
    }

    fun migrate() {
        db.migrate(MODULE, VaultStore::class.java.classLoader, *MIGRATIONS)
    }

    fun load(player: UUID): CompletableFuture<VaultPlayerData> {
        return db.queryAsync { conn ->
            val rods = mutableListOf<String>()
            conn.prepareStatement("SELECT rod_id FROM vault_unlocked_rods WHERE player_uuid = ? ORDER BY unlocked_at, rod_id").use { ps ->
                ps.setObject(1, player)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        rods.add(rs.getString(1))
                    }
                }
            }
            if (!rods.contains(FishingRodService.DEFAULT_STARTING_ROD)) {
                rods.add(0, FishingRodService.DEFAULT_STARTING_ROD)
            }

            val weapons = mutableListOf<String>()
            conn.prepareStatement("SELECT weapon_id FROM vault_unlocked_weapons WHERE player_uuid = ? ORDER BY unlocked_at, weapon_id").use { ps ->
                ps.setObject(1, player)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        weapons.add(rs.getString(1))
                    }
                }
            }
            if (weapons.none { it.equals(WeaponLoadoutService.DEFAULT_STARTING_WEAPON, ignoreCase = true) }) {
                weapons.add(0, WeaponLoadoutService.DEFAULT_STARTING_WEAPON)
            }

            var equippedWeapon = WeaponLoadoutService.DEFAULT_STARTING_WEAPON
            conn.prepareStatement("SELECT equipped_weapon FROM vault_weapon_loadouts WHERE player_uuid = ?").use { ps ->
                ps.setObject(1, player)
                ps.executeQuery().use { rs ->
                    if (rs.next()) {
                        val stored = rs.getString(1)
                        if (!stored.isNullOrBlank() && weapons.any { it.equals(stored, ignoreCase = true) }) {
                            equippedWeapon = stored
                        }
                    }
                }
            }

            val foundNpcs = mutableListOf<String>()
            conn.prepareStatement("SELECT npc_id FROM vault_found_npcs WHERE player_uuid = ? ORDER BY found_at, npc_id").use { ps ->
                ps.setObject(1, player)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        foundNpcs.add(rs.getString(1))
                    }
                }
            }

            VaultPlayerData(
                unlockedRods = rods,
                equippedWeapon = equippedWeapon,
                unlockedWeapons = weapons,
                foundNpcs = foundNpcs
            )
        }
    }

    fun unlockRods(player: UUID, rodIds: Collection<String>): CompletableFuture<Void> {
        val clean = rodIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (clean.isEmpty()) return CompletableFuture.completedFuture(null)
        return db.queryAsync { conn ->
            conn.prepareStatement(
                "INSERT INTO vault_unlocked_rods (player_uuid, rod_id) VALUES (?, ?) ON CONFLICT DO NOTHING"
            ).use { ps ->
                for (rodId in clean) {
                    ps.setObject(1, player)
                    ps.setString(2, rodId)
                    ps.addBatch()
                }
                ps.executeBatch()
            }
            null
        }
    }

    fun unlockWeapons(player: UUID, weaponIds: Collection<String>): CompletableFuture<Void> {
        val clean = weaponIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (clean.isEmpty()) return CompletableFuture.completedFuture(null)
        return db.queryAsync { conn ->
            conn.prepareStatement(
                "INSERT INTO vault_unlocked_weapons (player_uuid, weapon_id) VALUES (?, ?) ON CONFLICT DO NOTHING"
            ).use { ps ->
                for (weaponId in clean) {
                    ps.setObject(1, player)
                    ps.setString(2, weaponId)
                    ps.addBatch()
                }
                ps.executeBatch()
            }
            null
        }
    }

    fun equipWeapon(player: UUID, weaponId: String): CompletableFuture<Void> {
        return db.queryAsync { conn ->
            conn.prepareStatement(
                """
                INSERT INTO vault_weapon_loadouts (player_uuid, equipped_weapon, updated_at)
                VALUES (?, ?, now())
                ON CONFLICT (player_uuid) DO UPDATE
                SET equipped_weapon = EXCLUDED.equipped_weapon,
                    updated_at = now()
                """.trimIndent()
            ).use { ps ->
                ps.setObject(1, player)
                ps.setString(2, weaponId)
                ps.executeUpdate()
            }
            null
        }
    }

    fun markFoundNpcs(player: UUID, npcIds: Collection<String>): CompletableFuture<Void> {
        val clean = npcIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (clean.isEmpty()) return CompletableFuture.completedFuture(null)
        return db.queryAsync { conn ->
            conn.prepareStatement(
                "INSERT INTO vault_found_npcs (player_uuid, npc_id) VALUES (?, ?) ON CONFLICT DO NOTHING"
            ).use { ps ->
                for (npcId in clean) {
                    ps.setObject(1, player)
                    ps.setString(2, npcId)
                    ps.addBatch()
                }
                ps.executeBatch()
            }
            null
        }
    }
}
