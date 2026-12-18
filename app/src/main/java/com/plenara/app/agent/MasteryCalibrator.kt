package com.plenara.app.agent

import com.plenara.app.data.WrongAnswerEntity
import com.plenara.app.data.WrongStates
import com.plenara.app.data.effectiveWrongState
import kotlin.math.exp
import kotlin.math.sqrt

/** 掌握度证据的来源。id 与 concept_evidence.kind 列的取值一致。 */
enum class MasteryEvidenceKind(val id: String, val label: String) {
    QUIZ("quiz", "答题"),
    VARIANT("variant", "变式题"),
    DIAGNOSIS("diagnosis", "入门诊断"),
    REVIEW("review", "复习评分"),
    MODEL("model", "模型估计"),
    MANUAL("manual", "手动设定"),
    ;

    companion object {
        fun fromId(id: String?): MasteryEvidenceKind =
            entries.firstOrNull { it.id == id } ?: MODEL
    }
}

/** 一次证据校准的结果。weight 是本次证据实际使用的权重。 */
data class MasteryUpdate(
    val mastery: Double,
    val confidence: Double,
    val evidenceCount: Int,
    val weight: Double,
    val delta: Double,
)

/**
 * 证据驱动的掌握度校准（v0.11.0 学习闭环，纯本地确定性算法）。
 *
 * 思路：掌握度是带伪计数的加权平均。已有证据越多，先验越「重」，
 * 单条新证据推动的幅度越小；真实作答（答题/变式/诊断/复习）权重高，
 * 模型口头估计只占低权重，不能凭一句话把掌握度拉满。
 * 可信度只由证据条数（与新近程度）决定，与掌握度数值本身无关。
 */
object MasteryCalibrator {

    /** 新概念在没有任何证据时的先验掌握度。 */
    const val PRIOR_MASTERY = 0.35

    private const val DAY_MS = 86_400_000L

    /**
     * 各来源的基础权重。模型信号再乘上其自报置信度，且封顶 0.3，
     * 约为一道真实答题的三分之一。
     */
    fun weightFor(kind: MasteryEvidenceKind, modelConfidence: Double? = null): Double =
        when (kind) {
            MasteryEvidenceKind.QUIZ -> 1.0
            MasteryEvidenceKind.VARIANT -> 1.1
            MasteryEvidenceKind.DIAGNOSIS -> 0.9
            MasteryEvidenceKind.REVIEW -> 0.8
            MasteryEvidenceKind.MANUAL -> 0.5
            MasteryEvidenceKind.MODEL -> {
                val conf = (modelConfidence ?: 0.5).coerceIn(0.0, 1.0)
                (0.12 + 0.18 * conf).coerceAtMost(0.3)
            }
        }

    /** 答题结果转表现值：答对 1，答错 0。 */
    fun quizOutcome(correct: Boolean): Double = if (correct) 1.0 else 0.0

    /** 闪卡/概念复习评分转表现值：0 忘了 / 1 模糊 / 2 记得 / 3 熟练。 */
    fun reviewOutcome(grade: Int): Double = when (grade.coerceIn(0, 3)) {
        0 -> 0.0
        1 -> 0.4
        2 -> 0.75
        else -> 1.0
    }

    /** 诊断题难度（1 基础 / 2 核心 / 3 进阶）对权重的放大系数。 */
    fun difficultyFactor(difficulty: Int): Double = when (difficulty.coerceIn(1, 3)) {
        1 -> 0.85
        2 -> 1.0
        else -> 1.15
    }

    /**
     * 旧数据初始值平滑：没有答题证据背书的旧掌握度（多为模型估计）
     * 向 0.45 收缩，证据越少收缩越强；3 条以上证据后不再收缩。
     * 只用于校准的起点，不改写已存的展示值。
     */
    fun smoothedInitial(mastery: Double, evidenceCount: Int): Double {
        val m = mastery.coerceIn(0.0, 1.0)
        val keep = when {
            evidenceCount <= 0 -> 0.55
            evidenceCount == 1 -> 0.75
            evidenceCount == 2 -> 0.88
            else -> 1.0
        }
        return (0.45 + (m - 0.45) * keep).coerceIn(0.0, 1.0)
    }

    /**
     * 可信度 = 证据量的饱和函数：0 条为 0，约 5 条到三分之二，
     * 12 条以上超过 0.9。最近证据超过 30 天后缓慢衰减（下限系数 0.7），
     * 表示「曾经可信、但可能已经遗忘」。
     */
    fun confidence(
        evidenceCount: Int,
        lastEvidenceAt: Long = 0L,
        now: Long = System.currentTimeMillis(),
    ): Double {
        if (evidenceCount <= 0) return 0.0
        val base = 1.0 - exp(-evidenceCount / 4.5)
        if (lastEvidenceAt <= 0L || now <= lastEvidenceAt) return base
        val staleDays = (now - lastEvidenceAt).toDouble() / DAY_MS
        if (staleDays <= 30.0) return base
        val factor = (1.0 - (staleDays - 30.0) / 300.0).coerceIn(0.7, 1.0)
        return base * factor
    }

    fun confidenceLabel(
        evidenceCount: Int,
        lastEvidenceAt: Long = 0L,
        now: Long = System.currentTimeMillis(),
    ): String {
        if (evidenceCount <= 0) return "无证据"
        return when (confidence(evidenceCount, lastEvidenceAt, now)) {
            in 0.0..<0.35 -> "低"
            in 0.35..<0.65 -> "中"
            in 0.65..<0.85 -> "较高"
            else -> "高"
        }
    }

    /** 概念列表/知识地图共用的证据摘要文案。 */
    fun evidenceSummaryText(
        evidenceCount: Int,
        lastEvidenceAt: Long = 0L,
        now: Long = System.currentTimeMillis(),
    ): String {
        if (evidenceCount <= 0) return "暂无答题证据 · 可信度无证据"
        val pct = (confidence(evidenceCount, lastEvidenceAt, now) * 100).toInt()
        val label = confidenceLabel(evidenceCount, lastEvidenceAt, now)
        return "证据 $evidenceCount 条 · 可信度$label（$pct%）"
    }

    /**
     * 把一条新证据并入掌握度。
     *
     * [currentMastery] 为 null 表示新概念，从先验出发；
     * [outcome] 是本次表现 0..1（答对 1、答错 0、复习见 [reviewOutcome]、
     * 模型估计时传模型给的掌握度）；[priorEvidenceCount] 是并入前的证据条数。
     */
    fun apply(
        currentMastery: Double?,
        priorEvidenceCount: Int,
        kind: MasteryEvidenceKind,
        outcome: Double,
        modelConfidence: Double? = null,
        weightScale: Double = 1.0,
        now: Long = System.currentTimeMillis(),
    ): MasteryUpdate {
        val priorCount = priorEvidenceCount.coerceAtLeast(0)
        val base = if (currentMastery == null) {
            PRIOR_MASTERY
        } else {
            smoothedInitial(currentMastery, priorCount)
        }
        // 先验权重随证据量增长但封顶，避免学久了再也推不动。
        val priorWeight = (1.6 + 1.1 * sqrt(priorCount.toDouble())).coerceAtMost(5.5)
        val weight = weightFor(kind, modelConfidence) * weightScale.coerceIn(0.2, 2.0)
        val performance = outcome.coerceIn(0.0, 1.0)
        val updated = ((base * priorWeight + performance * weight) /
            (priorWeight + weight)).coerceIn(0.0, 1.0)
        val newCount = priorCount + 1
        return MasteryUpdate(
            mastery = updated,
            confidence = confidence(newCount, now, now),
            evidenceCount = newCount,
            weight = weight,
            delta = updated - (currentMastery ?: PRIOR_MASTERY),
        )
    }

    /** 模型 update_concept 信号的便捷入口（低权重）。 */
    fun applyModelSignal(
        currentMastery: Double?,
        priorEvidenceCount: Int,
        modelMastery: Double,
        modelConfidence: Double?,
        now: Long = System.currentTimeMillis(),
    ): MasteryUpdate = apply(
        currentMastery = currentMastery,
        priorEvidenceCount = priorEvidenceCount,
        kind = MasteryEvidenceKind.MODEL,
        outcome = modelMastery,
        modelConfidence = modelConfidence,
        now = now,
    )

    /** 校准后建议的下次复习间隔（天）：表现差或掌握低则尽快回访。 */
    fun nextReviewDays(mastery: Double, outcome: Double): Int = when {
        outcome < 0.5 -> 1
        mastery < 0.5 -> 2
        mastery < 0.75 -> 4
        outcome >= 1.0 -> 14
        else -> 7
    }
}

/** 错题四状态的统计快照（按有效状态计，含到期复测）。 */
data class WrongConquestStats(
    val pending: Int,
    val variant: Int,
    val conquered: Int,
    val retesting: Int,
    val dueRetest: Int,
) {
    val total: Int get() = pending + variant + conquered + retesting
}

/**
 * 错题攻克状态机（纯函数，输入旧实体输出新实体，落库由 ViewModel 做）。
 *
 * 待攻克 pending →（生成变式）变式中 variant →（变式答对）已攻克 conquered
 * →（复测到期）复测中 retesting（有效状态派生，不必写库）
 * →（复测答对）已攻克且间隔拉长 /（答错）回到待攻克。
 * mastered 字段与「已攻克」保持同步，兼容旧统计与导出。
 */
object WrongConquest {

    private const val DAY_MS = 86_400_000L

    /** 第 n 次攻克后的复测间隔（天）：3 → 7 → 14 → 30。 */
    fun retestIntervalDays(conquerCount: Int): Int = when {
        conquerCount <= 1 -> 3
        conquerCount == 2 -> 7
        conquerCount == 3 -> 14
        else -> 30
    }

    /** 开始生成/作答变式题时调用。 */
    fun startVariant(item: WrongAnswerEntity, now: Long): WrongAnswerEntity =
        item.copy(
            state = WrongStates.VARIANT,
            mastered = false,
            lastVariantAt = now,
        )

    /**
     * 变式题（或复测题）作答结果。答对即攻克并排间隔复测；
     * 答错记录一次变式失败并回到待攻克。
     */
    fun onVariantAnswered(
        item: WrongAnswerEntity,
        correct: Boolean,
        now: Long,
    ): WrongAnswerEntity {
        val attempts = item.variantCount + 1
        return if (correct) {
            val wins = item.variantCorrectCount + 1
            item.copy(
                state = WrongStates.CONQUERED,
                mastered = true,
                variantCount = attempts,
                variantCorrectCount = wins,
                lastVariantAt = now,
                lastAttemptAt = now,
                conqueredAt = now,
                nextRetestAt = now + retestIntervalDays(wins) * DAY_MS,
            )
        } else {
            item.copy(
                state = WrongStates.PENDING,
                mastered = false,
                variantCount = attempts,
                lastVariantAt = now,
                lastAttemptAt = now,
                nextRetestAt = 0L,
            )
        }
    }

    /**
     * 重做原题的结果。原题答对只说明记住了这道题，
     * 进入复测中等待变式验证，不直接攻克；答错回到待攻克。
     */
    fun onRedoAnswered(
        item: WrongAnswerEntity,
        correct: Boolean,
        now: Long,
    ): WrongAnswerEntity =
        if (correct) {
            item.copy(
                state = WrongStates.RETESTING,
                mastered = false,
                redoCount = item.redoCount + 1,
                lastAttemptAt = now,
                nextRetestAt = now,
            )
        } else {
            item.copy(
                state = WrongStates.PENDING,
                mastered = false,
                redoCount = item.redoCount + 1,
                lastAttemptAt = now,
                nextRetestAt = 0L,
            )
        }

    /** 手动标记已攻克：仍排一次 3 天后复测来验证。 */
    fun markConquered(item: WrongAnswerEntity, now: Long): WrongAnswerEntity =
        item.copy(
            state = WrongStates.CONQUERED,
            mastered = true,
            conqueredAt = now,
            nextRetestAt = now + retestIntervalDays(1) * DAY_MS,
        )

    /** 重新打开一道已攻克的错题。 */
    fun reopen(item: WrongAnswerEntity): WrongAnswerEntity =
        item.copy(
            state = WrongStates.PENDING,
            mastered = false,
            nextRetestAt = 0L,
        )

    fun stats(
        items: List<WrongAnswerEntity>,
        now: Long = System.currentTimeMillis(),
    ): WrongConquestStats {
        var pending = 0
        var variant = 0
        var conquered = 0
        var retesting = 0
        var due = 0
        items.forEach { item ->
            when (item.effectiveWrongState(now)) {
                WrongStates.VARIANT -> variant++
                WrongStates.CONQUERED -> conquered++
                WrongStates.RETESTING -> {
                    retesting++
                    if (item.nextRetestAt in 1..now) due++
                }
                else -> pending++
            }
        }
        return WrongConquestStats(pending, variant, conquered, retesting, due)
    }

    /**
     * 今日变式队列：到期复测最优先（按到期时间），其次待攻克（旧题优先），
     * 最后是卡在变式中超过一天的题。已攻克且未到期的不入队。
     */
    fun todayQueue(
        items: List<WrongAnswerEntity>,
        now: Long = System.currentTimeMillis(),
        limit: Int = 5,
    ): List<WrongAnswerEntity> {
        val dueRetest = items
            .filter { it.effectiveWrongState(now) == WrongStates.RETESTING }
            .sortedBy { if (it.nextRetestAt > 0) it.nextRetestAt else it.createdAt }
        val pending = items
            .filter { it.effectiveWrongState(now) == WrongStates.PENDING }
            .sortedBy { it.createdAt }
        val staleVariant = items
            .filter {
                it.effectiveWrongState(now) == WrongStates.VARIANT &&
                    now - it.lastVariantAt > DAY_MS
            }
            .sortedBy { it.lastVariantAt }
        return (dueRetest + pending + staleVariant)
            .distinctBy { it.id }
            .take(limit.coerceAtLeast(0))
    }
}
