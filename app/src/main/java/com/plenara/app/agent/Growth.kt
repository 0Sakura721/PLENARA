package com.plenara.app.agent

import com.plenara.app.data.GrowthEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import org.json.JSONObject

/** One achievement badge definition. [icon] is a single display character. */
data class BadgeDef(
    val id: String,
    val name: String,
    val description: String,
    val icon: String,
)

/** Snapshot of learner stats used for badge checks. */
data class GrowthStats(
    val xp: Int,
    val streakDays: Int,
    val conceptsMastered: Int,
    val totalQuizCorrect: Int,
    val totalReviews: Int,
    val totalTasksDone: Int,
    val wrongCleared: Boolean,
    val sessionsCount: Int,
    val sourcesCount: Int,
)

/**
 * Original growth system: XP, levels with Chinese titles, daily streak
 * with freeze cards （补签卡）, and achievement badges. Pure logic; the
 * ViewModel persists [GrowthEntity].
 */
object Growth {

    val BADGES: List<BadgeDef> = listOf(
        BadgeDef("first_steps", "启程", "完成第一次学习对话", "启"),
        BadgeDef("first_quiz", "初试锋芒", "第一次答对测验题", "锋"),
        BadgeDef("quiz_20", "百发百中", "累计答对 20 道题", "中"),
        BadgeDef("quiz_100", "题海无涯", "累计答对 100 道题", "题"),
        BadgeDef("review_50", "温故知新", "完成 50 次闪卡复习", "温"),
        BadgeDef("review_300", "记忆大师", "完成 300 次闪卡复习", "忆"),
        BadgeDef("streak_3", "三日之约", "连续学习 3 天", "三"),
        BadgeDef("streak_7", "一周坚持", "连续学习 7 天", "周"),
        BadgeDef("streak_30", "月度自律", "连续学习 30 天", "月"),
        BadgeDef("concepts_10", "初窥门径", "掌握度达标的概念达到 10 个", "门"),
        BadgeDef("concepts_30", "融会贯通", "掌握度达标的概念达到 30 个", "通"),
        BadgeDef("wrong_cleared", "错题清零", "错题本全部掌握", "清"),
        BadgeDef("tasks_10", "计划达人", "完成 10 个学习任务", "划"),
        BadgeDef("tasks_50", "执行力拉满", "完成 50 个学习任务", "行"),
        BadgeDef("source_1", "资料达人", "向资料库添加第一份资料", "资"),
        BadgeDef("level_5", "渐入佳境", "达到 5 级", "进"),
        BadgeDef("level_10", "学有所成", "达到 10 级", "成"),
    )

    private val LEVEL_TITLES = listOf(
        "初学者", "探索者", "求知者", "践行者", "思考者",
        "钻研者", "贯通者", "洞察者", "引路人", "大学者",
    )

    /** Cumulative XP required to reach [level] (level 1 = 0 XP). */
    fun xpForLevel(level: Int): Int {
        val l = level.coerceIn(1, 100_000).toLong()
        // Quadratic-ish curve: 100, 300, 600, 1000, 1500, ...
        return (50L * (l - 1) * l).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    fun levelForXp(xp: Int): Int {
        val safeXp = xp.coerceAtLeast(0)
        var level = 1
        while (level < 100_000 && xpForLevel(level + 1) <= safeXp) level++
        return level
    }

    fun levelTitle(level: Int): String =
        LEVEL_TITLES[(level - 1).coerceIn(0, LEVEL_TITLES.lastIndex)]

    fun dateKey(timestamp: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(timestamp)

    fun todayKey(): String = dateKey(System.currentTimeMillis())

    fun shiftDateKey(key: String, deltaDays: Int): String {
        val format = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val date = runCatching { format.parse(key) }.getOrNull() ?: return key
        val calendar = Calendar.getInstance().apply {
            time = date
            add(Calendar.DAY_OF_YEAR, deltaDays)
        }
        return format.format(calendar.time)
    }

    /**
     * Applies "active today" to streak state. Same day: unchanged.
     * Yesterday: streak + 1. One missed day with a freeze card: consume
     * the card, streak + 1. Otherwise streak resets to 1.
     * Returns (updated entity, freezeUsed).
     */
    fun touchStreak(growth: GrowthEntity, today: String = todayKey()): Pair<GrowthEntity, Boolean> {
        val last = growth.lastActiveDateKey
        if (last == today) return growth to false
        val yesterday = shiftDateKey(today, -1)
        val dayBefore = shiftDateKey(today, -2)
        return when {
            last.isEmpty() ->
                growth.copy(streakDays = 1, lastActiveDateKey = today) to false
            last == yesterday ->
                growth.copy(
                    streakDays = growth.streakDays + 1,
                    lastActiveDateKey = today,
                ) to false
            last == dayBefore && growth.freezeCount > 0 ->
                growth.copy(
                    streakDays = growth.streakDays + 1,
                    freezeCount = growth.freezeCount - 1,
                    lastActiveDateKey = today,
                ) to true
            else ->
                growth.copy(streakDays = 1, lastActiveDateKey = today) to false
        }
    }

    /** Badge ids whose conditions [stats] now satisfies. */
    fun earnedBadges(stats: GrowthStats): Set<String> {
        val earned = mutableSetOf<String>()
        if (stats.sessionsCount >= 1) earned += "first_steps"
        if (stats.totalQuizCorrect >= 1) earned += "first_quiz"
        if (stats.totalQuizCorrect >= 20) earned += "quiz_20"
        if (stats.totalQuizCorrect >= 100) earned += "quiz_100"
        if (stats.totalReviews >= 50) earned += "review_50"
        if (stats.totalReviews >= 300) earned += "review_300"
        if (stats.streakDays >= 3) earned += "streak_3"
        if (stats.streakDays >= 7) earned += "streak_7"
        if (stats.streakDays >= 30) earned += "streak_30"
        if (stats.conceptsMastered >= 10) earned += "concepts_10"
        if (stats.conceptsMastered >= 30) earned += "concepts_30"
        if (stats.wrongCleared) earned += "wrong_cleared"
        if (stats.totalTasksDone >= 10) earned += "tasks_10"
        if (stats.totalTasksDone >= 50) earned += "tasks_50"
        if (stats.sourcesCount >= 1) earned += "source_1"
        if (levelForXp(stats.xp) >= 5) earned += "level_5"
        if (levelForXp(stats.xp) >= 10) earned += "level_10"
        return earned
    }

    /** Parses badgesJson into badgeId -> unlock timestamp (tolerant). */
    fun parseBadges(json: String): Map<String, Long> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyMap()
        val result = mutableMapOf<String, Long>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            result[key] = root.optLong(key, 0)
        }
        return result
    }

    fun badgesToJson(badges: Map<String, Long>): String {
        val root = JSONObject()
        badges.forEach { (id, at) -> root.put(id, at) }
        return root.toString()
    }
}
