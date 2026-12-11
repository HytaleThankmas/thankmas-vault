package dev.rm20.thankmasvault.storage

import com.melodic.thankmasnet.NetConfig
import com.melodic.thankmasnet.NetCore
import dev.rm20.thankmasvault.fishing.FishingRodService
import dev.rm20.thankmasvault.weapon.WeaponLoadoutService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.net.Socket
import java.sql.DriverManager
import java.util.UUID

class VaultStoreIT {

    companion object {
        private val DOT_ENV: Map<String, String> by lazy {
            val map = mutableMapOf<String, String>()
            var dir: java.nio.file.Path? = java.nio.file.Path.of("").toAbsolutePath()
            while (dir != null) {
                val envFile = dir.resolve(".env")
                if (java.nio.file.Files.isRegularFile(envFile)) {
                    java.nio.file.Files.readAllLines(envFile).forEach { line ->
                        val trimmed = line.trim()
                        if (trimmed.isNotEmpty() && !trimmed.startsWith("#")) {
                            val eq = trimmed.indexOf('=')
                            if (eq > 0) map[trimmed.substring(0, eq).trim()] = trimmed.substring(eq + 1).trim()
                        }
                    }
                    break
                }
                dir = dir.parent
            }
            map
        }

        private fun envOrDefault(key: String, fallback: String): String =
            System.getenv(key)?.takeIf { it.isNotBlank() }
                ?: DOT_ENV[key]?.takeIf { it.isNotBlank() }
                ?: fallback

        private val PG_URL = envOrDefault("THANKMAS_TEST_POSTGRES_URL", "jdbc:postgresql://127.0.0.1:5432/hytale")
        private val PG_USER = envOrDefault("THANKMAS_TEST_POSTGRES_USER", "hytale")
        private val PG_PASS = envOrDefault("THANKMAS_TEST_POSTGRES_PASSWORD", "")
        private val REDIS_URL = envOrDefault("THANKMAS_TEST_REDIS_URL", "redis://127.0.0.1:6379")

        private fun reachable(port: Int): Boolean = try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", port), 500)
                true
            }
        } catch (_: Exception) {
            false
        }

        private fun server(id: String, environment: String): NetCore = NetCore(
            NetConfig(id, environment, PG_URL, PG_USER, PG_PASS, 2, REDIS_URL, null, 0)
        )
    }

    @BeforeEach
    fun requireServices() {
        assumeTrue(reachable(5432) && reachable(6379), "Postgres and Redis must be running")
        try {
            DriverManager.getConnection(PG_URL, PG_USER, PG_PASS).use { conn ->
                assumeTrue(conn.isValid(1), "Postgres test database must be accessible")
            }
        } catch (e: Exception) {
            assumeTrue(false, "Postgres test database is not accessible: ${e.message}")
        }
    }

    @Test
    fun rodsWeaponsAndFoundNpcsSyncAcrossServers() {
        val environment = "test-${UUID.randomUUID()}"
        server("a", environment).use { serverA ->
            server("b", environment).use { serverB ->
                val storeA = VaultStore(serverA.db()).apply { migrate() }
                val storeB = VaultStore(serverB.db()).apply { migrate() }

                val player = UUID.randomUUID()

                val initial = storeB.load(player).join()
                assertEquals(listOf(FishingRodService.DEFAULT_STARTING_ROD), initial.unlockedRods)
                assertEquals(listOf(WeaponLoadoutService.DEFAULT_STARTING_WEAPON), initial.unlockedWeapons)
                assertEquals(WeaponLoadoutService.DEFAULT_STARTING_WEAPON, initial.equippedWeapon)
                assertTrue(initial.foundNpcs.isEmpty())

                storeA.unlockRods(player, listOf("AA_Rod_Iron", "AA_Rod_Gold")).join()
                storeA.unlockWeapons(player, listOf("Weapon_Shortbow_Iron")).join()
                storeA.equipWeapon(player, "Weapon_Shortbow_Iron").join()
                storeA.markFoundNpcs(player, listOf("santa", "elf_sparky")).join()

                val loadedOnB = storeB.load(player).join()
                assertTrue(loadedOnB.unlockedRods.containsAll(listOf(FishingRodService.DEFAULT_STARTING_ROD, "AA_Rod_Iron", "AA_Rod_Gold")))
                assertTrue(loadedOnB.unlockedWeapons.containsAll(listOf(WeaponLoadoutService.DEFAULT_STARTING_WEAPON, "Weapon_Shortbow_Iron")))
                assertEquals("Weapon_Shortbow_Iron", loadedOnB.equippedWeapon)
                assertEquals(setOf("santa", "elf_sparky"), loadedOnB.foundNpcs.toSet())
            }
        }
    }
}
