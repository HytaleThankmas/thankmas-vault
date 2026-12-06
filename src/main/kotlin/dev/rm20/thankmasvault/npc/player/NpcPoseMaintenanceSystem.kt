package dev.rm20.thankmasvault.npc.player


import com.hypixel.hytale.component.Store
import com.hypixel.hytale.component.query.Query
import com.hypixel.hytale.component.system.DelayedSystem
import com.hypixel.hytale.protocol.AnimationSlot
import com.hypixel.hytale.server.core.modules.entity.component.ActiveAnimationComponent
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore
import dev.rm20.thankmasvault.npc.VaultNpcComponent
import java.util.function.BiConsumer
import java.util.function.Consumer

class NpcPoseMaintenanceSystem : DelayedSystem<EntityStore>(2.5f) {

    private val query: Query<EntityStore> = Query.or(PlayerNpcComponent.componentType, VaultNpcComponent.componentType)

    override fun delayedTick(dt: Float, systemIndex: Int, store: Store<EntityStore>) {
        store.forEachChunk(query, BiConsumer { chunk, commandBuffer ->
            for (i in 0 until chunk.size()) {
                val playerNpc = chunk.getComponent(i, PlayerNpcComponent.componentType)
                val vaultNpc = chunk.getComponent(i, VaultNpcComponent.componentType)
                val pose: String? = playerNpc?.pose?.takeIf { it.isNotBlank() } ?: vaultNpc?.pose?.takeIf { it.isNotBlank() }

                val ref = chunk.getReferenceTo(i)
                if (!ref.isValid) continue

                val isStatue = AppearanceHelper.isStatue(ref, store)
                if (isStatue) {
                    val activeAnim = chunk.getComponent(i, ActiveAnimationComponent.getComponentType())
                    val currentStatus = activeAnim?.activeAnimations?.getOrNull(AnimationSlot.Status.ordinal)
                    if (currentStatus == null || !currentStatus.equals("IdleStatue", ignoreCase = true)) {
                        commandBuffer.run(Consumer { deferredStore ->
                            AppearanceHelper.applyPose(ref, deferredStore, "IdleStatue")
                        })
                    }
                    continue
                }

                if (!pose.isNullOrBlank() && !pose.equals("None", ignoreCase = true)) {
                    val activeAnim = chunk.getComponent(i, ActiveAnimationComponent.getComponentType())
                    val currentStatus = activeAnim?.activeAnimations?.getOrNull(AnimationSlot.Status.ordinal)

                    // Only re-apply if the pose was actually interrupted or cleared (zero overhead when steady)
                    if (currentStatus == null || !currentStatus.equals(pose, ignoreCase = true)) {
                        commandBuffer.run(Consumer { deferredStore ->
                            AppearanceHelper.applyPose(ref, deferredStore, pose)
                        })
                    }
                }
            }
        })
    }
}
