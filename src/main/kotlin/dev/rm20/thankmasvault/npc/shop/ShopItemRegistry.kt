package dev.rm20.thankmasvault.npc.shop

import com.hypixel.hytale.server.core.universe.PlayerRef

object ShopItemRegistry {

    interface QuestChecker {
        /**
         * Checks if [questId] has been completed by [playerRef].
         */
        fun isQuestCompleted(playerRef: PlayerRef, questId: String): Boolean

        /**
         * Returns all completed quest IDs for [playerRef].
         */
        fun getCompletedQuestIds(playerRef: PlayerRef): Set<String>

        /**
         * Returns extra shop item IDs granted by active quests for [shopId].
         */
        fun getQuestShopItems(playerRef: PlayerRef, shopId: String): List<String> = emptyList()
    }

    private var questChecker: QuestChecker? = null

    @JvmStatic
    fun registerQuestChecker(checker: QuestChecker) {
        questChecker = checker
    }

    @JvmStatic
    fun isQuestCompleted(playerRef: PlayerRef, questId: String): Boolean {
        return questChecker?.isQuestCompleted(playerRef, questId) ?: false
    }

    @JvmStatic
    fun getCompletedQuestIds(playerRef: PlayerRef): Set<String> {
        return questChecker?.getCompletedQuestIds(playerRef) ?: emptySet()
    }

    @JvmStatic
    fun getQuestShopItems(playerRef: PlayerRef, shopId: String): List<String> {
        return questChecker?.getQuestShopItems(playerRef, shopId) ?: emptyList()
    }
}
