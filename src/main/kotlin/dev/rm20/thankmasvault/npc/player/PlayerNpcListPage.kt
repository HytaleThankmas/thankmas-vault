package dev.rm20.thankmasvault.npc.player

import acorn.thankmasdelivery.ThankmasDeliveryPlugin
import com.hypixel.hytale.codec.Codec
import com.hypixel.hytale.codec.KeyedCodec
import com.hypixel.hytale.codec.builder.BuilderCodec
import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.math.vector.Rotation3f
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType
import com.hypixel.hytale.server.core.Message
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport
import com.hypixel.hytale.server.core.ui.builder.EventData
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.Universe
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import org.joml.Vector3d
import javax.annotation.Nonnull

class PlayerNpcListPage(
    playerRef: PlayerRef
) : InteractiveCustomUIPage<PlayerNpcListPage.PlayerNpcPageData>(
    playerRef, CustomPageLifetime.CanDismissOrCloseThroughInteraction, PlayerNpcPageData.CODEC
) {

    override fun build(
        @Nonnull ref: Ref<EntityStore>,
        @Nonnull commandBuilder: UICommandBuilder,
        @Nonnull eventBuilder: UIEventBuilder,
        @Nonnull store: Store<EntityStore>
    ) {
        commandBuilder.append("NPC/PlayerNpcListPage.ui")

        val discoveredNpcs = PlayerNpcAPI.getFoundNpcs(playerRef, store)
        val allPlayerNpcs = PlayerNpcAPI.getAllPlayerNpcs()
        val doingDelivery = isDoingDelivery(playerRef)

        val foundCount = allPlayerNpcs.count {
            discoveredNpcs.contains(PlayerFoundNpcs.normalize(it.name))
        }
        val totalCount = allPlayerNpcs.size

        commandBuilder.set("#FoundSummary.Text", "$foundCount / $totalCount")
        commandBuilder.clear("#NpcGrid")
        eventBuilder.addEventBinding(CustomUIEventBindingType.Activating, "#Close", EventData.of("Action", "close"), false)

        for (i in allPlayerNpcs.indices) {
            val entry = allPlayerNpcs[i]
            val selector = "#NpcGrid[$i]"
            val normalizedName = PlayerFoundNpcs.normalize(entry.name)
            val isFound = discoveredNpcs.contains(normalizedName)
            val displayName = entry.getEffectiveDisplayName()
            val imagePath =
                if (!entry.icon.isNullOrBlank()) entry.icon!! else PlayerNpcAPI.resolvePlayerIconPath(entry.name)
            val canTeleport = isFound && !doingDelivery && parseCoords(entry.coords) != null

            commandBuilder.append("#NpcGrid", "NPC/PlayerNpcCard.ui")
            commandBuilder.set("$selector #CardButton.Disabled", !canTeleport)

            if (canTeleport) {
                eventBuilder.addEventBinding(
                    CustomUIEventBindingType.Activating,
                    "$selector #CardButton",
                    EventData(mapOf("Action" to "tp", "Target" to normalizedName)),
                    false
                )
            }

            if (isFound) {
                commandBuilder.set("$selector #PlayerImage.AssetPath", imagePath)
                commandBuilder.set("$selector #PlayerImage.Visible", true)
                commandBuilder.set("$selector #MaskPlayerImage.Visible", false)
                commandBuilder.set("$selector #PlayerName.Text", displayName)
                commandBuilder.set("$selector #PlayerName.Style.TextColor", "#FFFFFF")
                commandBuilder.set("$selector #FoundFrame.Visible", true)
                commandBuilder.set("$selector #Unknown.Visible", false)
            } else {
                commandBuilder.set("$selector #MaskPlayerImage.AssetPath", imagePath)
                commandBuilder.set("$selector #MaskPlayerImage.Visible", true)
                commandBuilder.set("$selector #PlayerImage.Visible", false)
                commandBuilder.set("$selector #PlayerName.Text", "Not Found")
            }
        }
    }

    override fun handleDataEvent(
        @Nonnull ref: Ref<EntityStore>, @Nonnull store: Store<EntityStore>, @Nonnull data: PlayerNpcPageData
    ) {
        when (data.action?.lowercase()) {
            "close", "back" -> close()
            "tp" -> {
                if (isDoingDelivery(playerRef)) {
                    playerRef.sendMessage(Message.raw("You cannot teleport to an NPC while doing a delivery."))
                    return
                }

                val targetKey = data.target?.trim().orEmpty()
                if (targetKey.isEmpty()) return

                val entry = PlayerNpcAPI.getAllPlayerNpcs().firstOrNull {
                    PlayerFoundNpcs.normalize(it.name) == PlayerFoundNpcs.normalize(targetKey)
                } ?: return

                if (!PlayerNpcAPI.hasInteracted(playerRef, store, entry.name)) {
                    playerRef.sendMessage(Message.raw("You haven't found ${entry.getEffectiveDisplayName()} yet."))
                    return
                }

                val targetPos = parseCoords(entry.coords) ?: run {
                    playerRef.sendMessage(Message.raw("No coordinates configured for ${entry.getEffectiveDisplayName()}."))
                    return
                }

                val configuredWorld = entry.world?.trim()?.ifBlank { null }
                val targetWorldName = configuredWorld ?: "Lobby"
                val targetWorld = Universe.get().getWorld(targetWorldName)
                    ?: Universe.get().worlds.values.firstOrNull {
                        it.name.equals(targetWorldName, ignoreCase = true)
                    }
                    ?: if (configuredWorld != null) {
                        playerRef.sendMessage(
                            Message.raw("Target world '$configuredWorld' for ${entry.getEffectiveDisplayName()} is not available.")
                        )
                        return
                    } else {
                        store.externalData.world
                    }

                val playerTransform = store.getComponent(ref, TransformComponent.getComponentType())
                val rotation = playerTransform?.rotation ?: Rotation3f()
                val teleport = Teleport(targetWorld, targetPos, rotation)
                store.putComponent(ref, Teleport.getComponentType(), teleport)

                playerRef.sendMessage(
                    Message.raw(
                        "Teleported to ${entry.getEffectiveDisplayName()} at ${targetPos.x.toInt()}, ${targetPos.y.toInt()}, ${targetPos.z.toInt()}"
                    )
                )
                close()
            }
        }
    }

    private fun isDoingDelivery(playerRef: PlayerRef): Boolean {
        return try {
            ThankmasDeliveryPlugin.get()?.deliveryService()?.hasActiveDelivery(playerRef.uuid) == true
        } catch (_: NoClassDefFoundError) {
            false
        } catch (_: Throwable) {
            false
        }
    }

    private fun parseCoords(coords: String?): Vector3d? {
        if (coords.isNullOrBlank()) return null
        val parts = coords.trim().split(Regex("[,\\s]+")).filter { it.isNotBlank() }
        if (parts.size < 3) return null
        val x = parts[0].toDoubleOrNull() ?: return null
        val y = parts[1].toDoubleOrNull() ?: return null
        val z = parts[2].toDoubleOrNull() ?: return null
        return Vector3d(x, y, z)
    }

    class PlayerNpcPageData {
        var action: String? = null
        var target: String? = null

        companion object {
            @JvmField
            val CODEC: BuilderCodec<PlayerNpcPageData> = BuilderCodec.builder(
                PlayerNpcPageData::class.java, { PlayerNpcPageData() })
                .append(KeyedCodec("Action", Codec.STRING), { data, s -> data.action = s }, { it.action ?: "" }).add()
                .append(KeyedCodec("Target", Codec.STRING), { data, s -> data.target = s }, { it.target ?: "" }).add()
                .build()
        }
    }
}
