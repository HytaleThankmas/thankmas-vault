package dev.rm20.thankmasvault.commands

import com.hypixel.hytale.server.core.Message
import com.hypixel.hytale.server.core.NameMatching
import com.hypixel.hytale.server.core.command.system.AbstractCommand
import com.hypixel.hytale.server.core.command.system.CommandContext
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection
import com.hypixel.hytale.server.core.permissions.provider.HytalePermissionsProvider
import com.hypixel.hytale.server.core.universe.PlayerRef
import com.hypixel.hytale.server.core.universe.Universe
import com.melodic.thankmasnet.NetworkPlayers
import com.melodic.thankmasnet.ThankmasNet
import dev.rm20.thankmasvault.economy.EconomyAPI
import dev.rm20.thankmasvault.economy.WalletComponent
import java.util.UUID
import java.util.concurrent.CompletableFuture
import javax.annotation.Nonnull

class AdminEconomyCommand : AbstractCommandCollection("eco", "Admin economy management") {

    enum class EcoAction { ADD, REMOVE, SET, GET }

    data class EcoAdminRequest(
        val targetUuid: String = "",
        val action: EcoAction = EcoAction.GET,
        val amount: Int = 0,
        val senderUuid: String? = null
    )

    companion object {
        private const val BUS_TOPIC = "thankmasvault.eco.admin"

        fun registerBusHandler() {
            ThankmasNet.get().core().bus().subscribe(BUS_TOPIC, EcoAdminRequest::class.java) { req ->
                val targetUuid = parseUuidOrNull(req.targetUuid) ?: return@subscribe
                val targetRef = Universe.get().getPlayer(targetUuid) ?: return@subscribe

                val ref = targetRef.reference
                if (ref == null || !ref.isValid) {
                    sendRemoteReply(req.senderUuid, Message.raw("[Economy] Player is not in a valid world."))
                    return@subscribe
                }

                applyLocalAction(targetRef, req.action, req.amount) { reply ->
                    sendRemoteReply(req.senderUuid, reply)
                }
            }
        }

        private fun sendRemoteReply(senderUuidStr: String?, message: Message) {
            val senderUuid = parseUuidOrNull(senderUuidStr) ?: return
            ThankmasNet.get().sendMessage(senderUuid, message)
        }

        private fun parseUuidOrNull(raw: String?): UUID? {
            if (raw.isNullOrBlank()) return null
            return try {
                UUID.fromString(raw.trim())
            } catch (_: IllegalArgumentException) {
                null
            }
        }

        private fun findLocalPlayer(input: String): PlayerRef? {
            val trimmed = input.trim()
            if (trimmed.isEmpty()) return null
            val universe = Universe.get()
            val byUuid = parseUuidOrNull(trimmed)?.let { universe.getPlayer(it) }
            if (byUuid != null) return byUuid
            return universe.getPlayerByUsername(trimmed, NameMatching.EXACT_IGNORE_CASE)
        }

        private fun applyLocalAction(
            targetRef: PlayerRef,
            action: EcoAction,
            amount: Int,
            reply: (Message) -> Unit
        ) {
            val ref = targetRef.reference
            if (ref == null || !ref.isValid) {
                reply(Message.raw("[Economy] Player is not in a valid world."))
                return
            }

            val store = ref.store
            val world = store.externalData.world

            world.execute {
                when (action) {
                    EcoAction.ADD -> {
                        EconomyAPI.deposit(ref, store, amount)
                        val newBal = store.getComponent(ref, WalletComponent.componentType)?.balance ?: 0
                        reply(Message.raw("[Economy] Added $amount coins to ${targetRef.username}. New balance: $newBal"))
                        targetRef.sendMessage(Message.raw("[Economy] +$amount coins have been added to your wallet! (Total: $newBal)"))
                    }

                    EcoAction.REMOVE -> {
                        val success = EconomyAPI.withdraw(ref, store, amount)
                        val newBal = store.getComponent(ref, WalletComponent.componentType)?.balance ?: 0
                        if (success) {
                            reply(Message.raw("[Economy] Removed $amount coins from ${targetRef.username}. New balance: $newBal"))
                            targetRef.sendMessage(Message.raw("[Economy] -$amount coins were deducted from your wallet! (Total: $newBal)"))
                        } else {
                            reply(Message.raw("[Economy] Could not remove $amount coins; ${targetRef.username} only has $newBal coins."))
                        }
                    }

                    EcoAction.SET -> {
                        var wallet = store.getComponent(ref, WalletComponent.componentType)
                        if (wallet == null) {
                            wallet = WalletComponent(amount)
                        } else {
                            wallet.setCoins(amount)
                        }
                        store.putComponent(ref, WalletComponent.componentType, wallet)
                        reply(Message.raw("[Economy] Set ${targetRef.username}'s balance to $amount coins."))
                        targetRef.sendMessage(Message.raw("[Economy] Your balance was set to $amount coins by an administrator."))
                    }

                    EcoAction.GET -> {
                        val wallet = store.getComponent(ref, WalletComponent.componentType) ?: WalletComponent(0)
                        reply(Message.raw("[Economy] ${targetRef.username} has ${wallet.balance} coins."))
                    }
                }
            }
        }

        private fun dispatchEcoCommand(
            context: CommandContext,
            playerInput: String,
            action: EcoAction,
            amount: Int = 0
        ): CompletableFuture<Void> {
            val localTarget = findLocalPlayer(playerInput)
            if (localTarget != null) {
                applyLocalAction(localTarget, action, amount) { msg -> context.sendMessage(msg) }
                return CompletableFuture.completedFuture(null)
            }

            val senderUuid = if (context.isPlayer) context.sender().uuid.toString() else null
            val netCore = ThankmasNet.get().core()

            return CompletableFuture.runAsync({
                val targetUuid = parseUuidOrNull(playerInput)
                    ?: netCore.presence().findByName(playerInput.trim()).orElse(null)

                if (targetUuid == null) {
                    context.sendMessage(Message.raw("[Economy] Player '$playerInput' is not online on any server."))
                    return@runAsync
                }

                val serverOpt = netCore.presence().serverOf(targetUuid)
                if (serverOpt.isEmpty) {
                    context.sendMessage(Message.raw("[Economy] Player '$playerInput' is offline."))
                    return@runAsync
                }

                netCore.bus().publish(
                    BUS_TOPIC,
                    EcoAdminRequest(targetUuid.toString(), action, amount, senderUuid)
                )
                if (senderUuid == null) {
                    context.sendMessage(
                        Message.raw("[Economy] Forwarded ${action.name.lowercase()} for $playerInput to ${serverOpt.get()}.")
                    )
                }
            }, netCore.ioExecutor())
        }
    }

    init {
        addAliases("economy")
        setPermissionGroups(HytalePermissionsProvider.GROUP_ADMIN)

        addSubCommand(AddSubCommand())
        addSubCommand(RemoveSubCommand())
        addSubCommand(SetSubCommand())
        addSubCommand(GetSubCommand())
    }

    private class AddSubCommand : AbstractCommand("add", "Add coins to a player's balance") {
        private val playerArg = withRequiredArg("player", "Target player username or UUID", NetworkPlayers.nameArg())
        private val amountArg = withRequiredArg("amount", "Amount of coins to add", ArgTypes.INTEGER)

        init {
            setPermissionGroups(HytalePermissionsProvider.GROUP_ADMIN)
        }

        override fun execute(@Nonnull context: CommandContext): CompletableFuture<Void> {
            val playerInput = playerArg.get(context)
            val amount = amountArg.get(context)
            if (amount <= 0) {
                context.sendMessage(Message.raw("[Economy] Amount must be greater than 0."))
                return CompletableFuture.completedFuture(null)
            }
            return dispatchEcoCommand(context, playerInput, EcoAction.ADD, amount)
        }
    }

    private class RemoveSubCommand : AbstractCommand("remove", "Remove coins from a player's balance") {
        private val playerArg = withRequiredArg("player", "Target player username or UUID", NetworkPlayers.nameArg())
        private val amountArg = withRequiredArg("amount", "Amount of coins to remove", ArgTypes.INTEGER)

        init {
            addAliases("take")
            setPermissionGroups(HytalePermissionsProvider.GROUP_ADMIN)
        }

        override fun execute(@Nonnull context: CommandContext): CompletableFuture<Void> {
            val playerInput = playerArg.get(context)
            val amount = amountArg.get(context)
            if (amount <= 0) {
                context.sendMessage(Message.raw("[Economy] Amount must be greater than 0."))
                return CompletableFuture.completedFuture(null)
            }
            return dispatchEcoCommand(context, playerInput, EcoAction.REMOVE, amount)
        }
    }

    private class SetSubCommand : AbstractCommand("set", "Set a player's coin balance") {
        private val playerArg = withRequiredArg("player", "Target player username or UUID", NetworkPlayers.nameArg())
        private val amountArg = withRequiredArg("amount", "New balance amount", ArgTypes.INTEGER)

        init {
            setPermissionGroups(HytalePermissionsProvider.GROUP_ADMIN)
        }

        override fun execute(@Nonnull context: CommandContext): CompletableFuture<Void> {
            val playerInput = playerArg.get(context)
            val amount = amountArg.get(context)
            if (amount < 0) {
                context.sendMessage(Message.raw("[Economy] Balance cannot be negative."))
                return CompletableFuture.completedFuture(null)
            }
            return dispatchEcoCommand(context, playerInput, EcoAction.SET, amount)
        }
    }

    private class GetSubCommand : AbstractCommand("get", "View a player's coin balance") {
        private val playerArg = withRequiredArg("player", "Target player username or UUID", NetworkPlayers.nameArg())

        init {
            addAliases("view", "bal")
            setPermissionGroups(HytalePermissionsProvider.GROUP_ADMIN)
        }

        override fun execute(@Nonnull context: CommandContext): CompletableFuture<Void> {
            return dispatchEcoCommand(context, playerArg.get(context), EcoAction.GET)
        }
    }
}
