package com.plenara.app.ui

import com.plenara.app.data.ConceptEntity
import com.plenara.app.data.DeckEntity

/** Pure state derivation for the v0.14 学习舱 / 课程 pages. */
object StudyCabinLogic {
    fun greetingForHour(hour: Int): String = when (hour) {
        in 5..10 -> "早上好"
        in 11..13 -> "中午好"
        in 14..17 -> "下午好"
        else -> "晚上好"
    }

    fun latestDeck(decks: List<DeckEntity>): DeckEntity? =
        decks.filter { it.deletedAt == 0L }.maxByOrNull { it.updatedAt }

    /** Generated pages over outline sections, clamped for display. */
    fun deckProgress(deck: DeckEntity?): Float {
        if (deck == null) return 0f
        val outline = countJsonTitles(deck.outlineJson)
        val pages = countJsonTitles(deck.pagesJson)
        return when {
            outline > 0 -> (pages.toFloat() / outline).coerceIn(0f, 1f)
            pages > 0 -> 1f
            else -> 0f
        }
    }

    fun deckPageLabel(deck: DeckEntity?): String {
        if (deck == null) return "还没有课程"
        val outline = countJsonTitles(deck.outlineJson)
        val pages = countJsonTitles(deck.pagesJson)
        return when {
            outline > 0 -> "已生成 $pages / $outline 节"
            pages > 0 -> "共 $pages 页讲义"
            else -> "大纲准备中"
        }
    }

    fun averageMasteryPercent(concepts: List<ConceptEntity>): Int =
        if (concepts.isEmpty()) 0
        else (concepts.sumOf { it.mastery.coerceIn(0.0, 1.0) } /
            concepts.size * 100).toInt()

    enum class PathState { MASTERED, CURRENT, LOCKED }

    data class PathNode(
        val title: String,
        val subtitle: String,
        val state: PathState,
    )

    /**
     * Learning path from real concepts: solid concepts first, then the
     * weakest active concept as current, remaining weak concepts locked
     * behind it. No fabricated sample nodes.
     */
    fun learningPath(concepts: List<ConceptEntity>, limit: Int = 8): List<PathNode> {
        if (concepts.isEmpty()) return emptyList()
        val mastered = concepts.filter { it.mastery >= 0.8 }
            .sortedByDescending { it.mastery }
        val active = concepts.filter { it.mastery < 0.8 }
            .sortedByDescending { it.mastery }
        val nodes = mutableListOf<PathNode>()
        mastered.take(3).forEach {
            nodes += PathNode(
                it.name,
                "掌握度 ${(it.mastery * 100).toInt()}%",
                PathState.MASTERED,
            )
        }
        active.firstOrNull()?.let {
            nodes += PathNode(
                it.name,
                "正在攻克 · 掌握度 ${(it.mastery * 100).toInt()}%",
                PathState.CURRENT,
            )
        }
        active.drop(1).forEach {
            nodes += PathNode(
                it.name,
                "掌握度 ${(it.mastery * 100).toInt()}% · 随后解锁",
                PathState.LOCKED,
            )
        }
        return nodes.take(limit)
    }

    private fun countJsonTitles(json: String): Int {
        if (json.isBlank() || json == "[]") return 0
        return Regex("\"title\"\\s*:").findAll(json).count()
    }
}
