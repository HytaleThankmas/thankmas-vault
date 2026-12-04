package dev.rm20.thankmasvault.commands

import com.hypixel.hytale.assetstore.map.AssetMapWithIndexes
import com.hypixel.hytale.builtin.points.PointsPlugin
import com.hypixel.hytale.builtin.points.manager.PointEntry
import com.hypixel.hytale.component.Ref
import com.hypixel.hytale.component.RemoveReason
import com.hypixel.hytale.component.Store
import com.hypixel.hytale.component.query.Query
import com.hypixel.hytale.math.util.ChunkUtil
import com.hypixel.hytale.math.vector.Rotation3f
import com.hypixel.hytale.server.core.Message
import com.hypixel.hytale.server.core.asset.type.model.config.Model
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset
import com.hypixel.hytale.server.core.command.system.CommandContext
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent
import com.hypixel.hytale.server.core.permissions.provider.HytalePermissionsProvider
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.world.World
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import com.hypixel.hytale.server.npc.NPCPlugin
import dev.rm20.thankmasvault.npc.NpcNameplateHelper
import dev.rm20.thankmasvault.npc.VaultNpcComponent
import dev.rm20.thankmasvault.npc.player.AppearanceHelper
import dev.rm20.thankmasvault.npc.player.PlayerNpcComponent
import dev.rm20.thankmasvault.npc.statue.StatueOrientationService
import org.joml.Vector3d
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.BiConsumer
import javax.annotation.Nonnull

class RespawnStatuesCommand : AbstractPlayerCommand(
    "respawnstatues", "Remove and respawn player statues from *_Statue points in this world"
) {

    companion object {
        private const val BATCH_SIZE = 1
        private const val BATCH_DELAY_MS = 100L
        private const val DEFAULT_RADIUS = 50.0
    }

    private val overlayArg = withOptionalArg("overlay", "Statue overlay (stone, gold, none)", ArgTypes.STRING)
    private val radiusArg = withOptionalArg("radius", "Radius in blocks around player (default: 50)", ArgTypes.FLOAT)

    init {
        setPermissionGroups(HytalePermissionsProvider.GROUP_ADMIN)
    }

    override fun execute(
        @Nonnull context: CommandContext,
        @Nonnull store: Store<EntityStore>,
        @Nonnull ref: Ref<EntityStore>,
        @Nonnull playerRef: PlayerRef,
        @Nonnull world: World
    ) {
        val overlayType = if (overlayArg.provided(context)) {
            overlayArg.get(context).trim().lowercase()
        } else {
            "stone"
        }
        val poseName = "IdleStatue"
        val radius = if (radiusArg.provided(context)) {
            radiusArg.get(context).toDouble().coerceAtLeast(1.0)
        } else {
            DEFAULT_RADIUS
        }
        val radiusSq = radius * radius

        val playerTransform = store.getComponent(ref, TransformComponent.getComponentType())
        if (playerTransform == null) {
            context.sendMessage(Message.raw("[VaultNPC] Could not determine your position."))
            return
        }
        val playerPos = playerTransform.position

        val npcPlugin = NPCPlugin.get()
        val roleIndex = listOf("Statue_NPC", "Shops/Statue_NPC")
            .asSequence()
            .map { npcPlugin.getIndex(it) }
            .firstOrNull { it != AssetMapWithIndexes.NOT_FOUND }
        if (roleIndex == null) {
            context.sendMessage(Message.raw("[VaultNPC] Could not find a valid NPC role for spawning statues."))
            return
        }

        val existingByPointId = HashMap<String, MutableList<Ref<EntityStore>>>()
        store.forEachChunk(Query.and(VaultNpcComponent.componentType), BiConsumer { chunk, _ ->
            for (i in 0 until chunk.size()) {
                val vaultNpc = chunk.getComponent(i, VaultNpcComponent.componentType) ?: continue
                if (vaultNpc.pointId.isNotBlank()) {
                    val entityRef = chunk.getReferenceTo(i)
                    if (entityRef.isValid) {
                        existingByPointId.getOrPut(vaultNpc.pointId) { mutableListOf() }.add(entityRef)
                    }
                }
            }
        })

        val manager = store.getResource(PointsPlugin.get().managerResourceType)
        val allPoints = manager.points.toList()

        val statuePoints = allPoints.filter { point ->
            val name = point.name ?: return@filter false
            if (!name.endsWith("_Statue", ignoreCase = true) && !name.equals("Statue_Point", ignoreCase = true)) {
                return@filter false
            }
            val dx = point.position.x - playerPos.x
            val dy = point.position.y - playerPos.y
            val dz = point.position.z - playerPos.z
            dx * dx + dy * dy + dz * dz <= radiusSq
        }

        if (statuePoints.isEmpty()) {
            context.sendMessage(
                Message.raw("[VaultNPC] No *_Statue points found within ${radius.toInt()} blocks in world '${world.name}'.")
            )
            return
        }

        val existingToRemoveCount = statuePoints.sumOf { existingByPointId[it.id]?.size ?: 0 }

        val fallbackModel = ModelAsset.getAssetMap().getAsset("Player")?.let {
            Model.createScaledModel(it, 1.0f)
        }

        context.sendMessage(
            Message.raw(
                "[VaultNPC] Respawning ${statuePoints.size} statue(s) in '${world.name}' " +
                    "(removing $existingToRemoveCount existing, $BATCH_SIZE per ${BATCH_DELAY_MS}ms)..."
            )
        )

        val removedCount = AtomicInteger(0)
        val spawnedCount = AtomicInteger(0)
        val failedCount = AtomicInteger(0)

        spawnBatch(
            points = statuePoints,
            startIndex = 0,
            existingByPointId = existingByPointId,
            world = world,
            store = store,
            npcPlugin = npcPlugin,
            roleIndex = roleIndex,
            fallbackModel = fallbackModel,
            overlayType = overlayType,
            poseName = poseName,
            playerRef = playerRef,
            removedCount = removedCount,
            spawnedCount = spawnedCount,
            failedCount = failedCount
        )
    }

    private fun spawnBatch(
        points: List<PointEntry>,
        startIndex: Int,
        existingByPointId: Map<String, List<Ref<EntityStore>>>,
        world: World,
        store: Store<EntityStore>,
        npcPlugin: NPCPlugin,
        roleIndex: Int,
        fallbackModel: Model?,
        overlayType: String,
        poseName: String,
        playerRef: PlayerRef,
        removedCount: AtomicInteger,
        spawnedCount: AtomicInteger,
        failedCount: AtomicInteger
    ) {
        if (startIndex >= points.size) {
            playerRef.sendMessage(
                Message.raw(
                    "[VaultNPC] Finished respawning statues in '${world.name}': " +
                        "${removedCount.get()} removed, ${spawnedCount.get()} spawned, ${failedCount.get()} failed."
                )
            )
            return
        }

        val endIndex = minOf(startIndex + BATCH_SIZE, points.size)
        for (i in startIndex until endIndex) {
            val point = points[i]
            spawnSingleStatue(
                point = point,
                existingRefs = existingByPointId[point.id].orEmpty(),
                world = world,
                store = store,
                npcPlugin = npcPlugin,
                roleIndex = roleIndex,
                fallbackModel = fallbackModel,
                overlayType = overlayType,
                poseName = poseName,
                removedCount = removedCount,
                spawnedCount = spawnedCount,
                failedCount = failedCount
            )
        }

        CompletableFuture.runAsync({
            world.execute {
                spawnBatch(
                    points = points,
                    startIndex = endIndex,
                    existingByPointId = existingByPointId,
                    world = world,
                    store = store,
                    npcPlugin = npcPlugin,
                    roleIndex = roleIndex,
                    fallbackModel = fallbackModel,
                    overlayType = overlayType,
                    poseName = poseName,
                    playerRef = playerRef,
                    removedCount = removedCount,
                    spawnedCount = spawnedCount,
                    failedCount = failedCount
                )
            }
        }, CompletableFuture.delayedExecutor(BATCH_DELAY_MS, TimeUnit.MILLISECONDS))
    }

    private fun spawnSingleStatue(
        point: PointEntry,
        existingRefs: List<Ref<EntityStore>>,
        world: World,
        store: Store<EntityStore>,
        npcPlugin: NPCPlugin,
        roleIndex: Int,
        fallbackModel: Model?,
        overlayType: String,
        poseName: String,
        removedCount: AtomicInteger,
        spawnedCount: AtomicInteger,
        failedCount: AtomicInteger
    ) {
        val pointName = point.name ?: "Statue_Point"
        val statueName = if (pointName.endsWith("_Statue", ignoreCase = true) && pointName.length > 7) {
            pointName.substring(0, pointName.length - 7).trim()
        } else {
            "Statue"
        }

        val spawnPos = Vector3d(
            point.position.x,
            point.position.y - StatueOrientationService.STATUE_POINT_HEIGHT_OFFSET,
            point.position.z
        )
        val yawRad = Math.toRadians(point.rotation.y.toDouble()).toFloat()
        val spawnRot = Rotation3f(0f, yawRad, 0f)
        val chunkIndex = ChunkUtil.indexChunkFromBlock(spawnPos.x, spawnPos.z)

        world.chunkStore.getChunkReferenceAsync(chunkIndex).thenRun {
            world.execute {
                val preservedModel = existingByPointModel(existingRefs, store)
                for (oldRef in existingRefs) {
                    if (oldRef.isValid) {
                        store.removeEntity(oldRef, RemoveReason.REMOVE)
                        removedCount.incrementAndGet()
                    }
                }

                val npcPair = npcPlugin.spawnEntity(
                    store, roleIndex, spawnPos, spawnRot, fallbackModel
                ) { _, npcEntityRef, entityStore ->
                    entityStore.externalData.world.execute {
                        if (!npcEntityRef.isValid) return@execute

                        val config = entityStore.getComponent(npcEntityRef, VaultNpcComponent.componentType)
                            ?: VaultNpcComponent()
                        config.displayName = statueName
                        config.isStatue = true
                        config.statueOverlay = overlayType
                        config.pose = poseName
                        config.pointId = point.id
                        if (preservedModel.isNotBlank()) {
                            config.model = preservedModel
                        }
                        entityStore.putComponent(npcEntityRef, VaultNpcComponent.componentType, config)

                        val playerNpcComp = entityStore.getComponent(npcEntityRef, PlayerNpcComponent.componentType)
                            ?: PlayerNpcComponent()
                        playerNpcComp.isStatue = true
                        playerNpcComp.statueOverlay = overlayType
                        playerNpcComp.pose = poseName
                        entityStore.putComponent(npcEntityRef, PlayerNpcComponent.componentType, playerNpcComp)

                        NpcNameplateHelper.applyNameplate(npcEntityRef, statueName, entityStore)

                        if (preservedModel.isNotBlank()) {
                            AppearanceHelper.applySavedAppearance(npcEntityRef, entityStore, config)
                        } else if (!statueName.equals("Statue", ignoreCase = true)) {
                            AppearanceHelper.copyPlayerAppearanceByUsername(
                                statueName, npcEntityRef, entityStore, saveToConfig = true
                            ).thenAccept { success ->
                                if (!success) {
                                    entityStore.externalData.world.execute {
                                        if (npcEntityRef.isValid) {
                                            AppearanceHelper.applySavedAppearance(npcEntityRef, entityStore, config)
                                        }
                                    }
                                }
                            }
                        } else {
                            AppearanceHelper.applySavedAppearance(npcEntityRef, entityStore, config)
                        }
                    }
                }

                if (npcPair != null) {
                    spawnedCount.incrementAndGet()
                } else {
                    failedCount.incrementAndGet()
                }
            }
        }
    }

    private fun existingByPointModel(existingRefs: List<Ref<EntityStore>>, store: Store<EntityStore>): String {
        for (oldRef in existingRefs) {
            if (!oldRef.isValid) continue
            val model = store.getComponent(oldRef, VaultNpcComponent.componentType)?.model
            if (!model.isNullOrBlank()) {
                return model
            }
        }
        return ""
    }
}
