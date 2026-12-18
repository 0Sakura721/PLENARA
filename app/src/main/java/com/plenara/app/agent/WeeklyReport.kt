package com.plenara.app.agent

import com.plenara.app.data.ConceptEntity
import com.plenara.app.data.ConceptEvidenceEntity
import com.plenara.app.data.FlashcardEntity
import com.plenara.app.data.QuizAttemptEntity
import com.plenara.app.data.WeeklyReportEntity
import com.plenara.app.data.WrongAnswerEntity
import com.plenara.app.data.effectiveWrongState
import com.plenara.app.data.WrongStates
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.exp
import org.json.JSONArray
import org.json.JSONObject

/** 一个概念的遗忘风险（预计保留率越低越靠前）。 */
data class ForgettingRisk(
    val concept: String,
    val mastery: Double,
    /** 预计保留率 0..1。 */
    val retention: Double,
    val daysSinceLearned: Int,
    val overdue: Boolean,
)

/** 本地聚合出的一周学习统计（全部由本地数据推导，无需模型）。 */
data class WeeklyStats(
    /** 周一日期键 yyyy-MM-dd。 */
    val weekStartKey: String,
    /** 周日日期键 yyyy-MM-dd。 */
    val weekEndKey: String,
    val activeDays: Int,
    /** 学习时长近似（分钟）：由消息时间簇推导，仅供参考。 */
    val studyMinutesApprox: Int,
    val messageCount: Int,
    val quizTotal: Int,
    val quizCorrect: Int,
    val reviewCount: Int,
    val newConcepts: List<String>,
    val conqueredCount: Int,
    val wrongPending: Int,
    val forgettingRisks: List<ForgettingRisk>,
    val streakDays: Int = 0,
    val xpGained: Int? = null,
) {
    val quizAccuracy: Double?
        get() = if (quizTotal > 0) quizCorrect.toDouble() / quizTotal else null
}

/** 周报成品：本地正文 + 可选模型点评（无 key 时纯本地版完整可用）。 */
data class WeeklyReportData(
    val stats: WeeklyStats,
    val headline: String,
    val bodyMarkdown: String,
    val suggestions: List<String>,
    val modelComment: String? = null,
) {
    /** 存笔记/分享用的纯文本（Markdown 即可直接粘贴）。 */
    fun shareText(): String = buildString {
        append(bodyMarkdown.trim())
        modelComment?.takeIf { it.isNotBlank() }?.let {
            append("\n\n## 导师点评\n\n").append(it.trim())
        }
        append("\n\n—— PLENARA 学习周报")
    }

    fun toEntity(now: Long): WeeklyReportEntity = WeeklyReportEntity(
        weekStartKey = stats.weekStartKey,
        weekEndKey = stats.weekEndKey,
        createdAt = now,
        updatedAt = now,
        statsJson = WeeklyReports.statsToJson(stats),
        reportText = bodyMarkdown,
        modelComment = modelComment,
    )
}

/** 周报聚合的输入。调用方传手头已有的数据，缺省为空，不强求全量。 */
data class WeeklyInput(
    val messageTimestamps: List<Long> = emptyList(),
    val quizAttempts: List<QuizAttemptEntity> = emptyList(),
    val flashcards: List<FlashcardEntity> = emptyList(),
    val concepts: List<ConceptEntity> = emptyList(),
    val wrongAnswers: List<WrongAnswerEntity> = emptyList(),
    /** 本周证据（有则复习数按证据计，更准）。 */
    val evidence: List<ConceptEvidenceEntity> = emptyList(),
    val streakDays: Int = 0,
    val xpGained: Int? = null,
)

/**
 * 学习周报（v0.11.0 学习闭环）：本地统计聚合 + 报告文本生成，纯函数优先。
 * 模型点评是可选增强：无 key 时纯本地版照常生成、存笔记、分享。
 */
object WeeklyReports {

    private const val DAY_MS = 86_400_000L

    // ---- 周界与周一提示（纯函数） ----

    /** 包含 [now] 的自然周（周一为始）的周一零点。 */
    fun weekStartMillis(now: Long): Long {
        val calendar = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        // Calendar: 周日=1 … 周六=7；距周一的天数：
        val sinceMonday = (calendar.get(Calendar.DAY_OF_WEEK) + 5) % 7
        calendar.add(Calendar.DAY_OF_YEAR, -sinceMonday)
        return calendar.timeInMillis
    }

    fun dateKey(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(millis)

    fun weekStartKey(now: Long): String = dateKey(weekStartMillis(now))

    fun isMonday(now: Long): Boolean =
        Calendar.getInstance().apply { timeInMillis = now }
            .get(Calendar.DAY_OF_WEEK) == Calendar.MONDAY

    /**
     * 周报应覆盖哪一周：周一提示时看刚结束的上一周，
     * 其余时间看本周至今。返回 [start, end) 毫秒区间。
     */
    fun reportRange(now: Long): Pair<Long, Long> {
        val thisWeekStart = weekStartMillis(now)
        return if (isMonday(now)) {
            addDays(thisWeekStart, -7) to thisWeekStart
        } else {
            thisWeekStart to addDays(thisWeekStart, 7)
        }
    }

    /** 按日历加天（跨夏令时仍落在零点）。 */
    fun addDays(millis: Long, days: Int): Long =
        Calendar.getInstance().apply {
            timeInMillis = millis
            add(Calendar.DAY_OF_YEAR, days)
        }.timeInMillis

    /**
     * 周一是否提示看周报。[lastHintWeekStartKey] 是上次提示过的周一键，
     * 同一周只提示一次。设置项 Preferences.weeklyReportMondayHint 控制开关。
     */
    fun shouldHintMonday(
        now: Long,
        enabled: Boolean,
        lastHintWeekStartKey: String?,
    ): Boolean {
        if (!enabled || !isMonday(now)) return false
        return lastHintWeekStartKey != weekStartKey(now)
    }

    fun mondayHintText(): String = "上周的学习周报生成好了，看看这一周的收获与遗忘风险。"

    // ---- 聚合 ----

    fun aggregate(input: WeeklyInput, now: Long = System.currentTimeMillis()): WeeklyStats {
        val (start, end) = reportRange(now)
        fun inWeek(at: Long): Boolean = at in start until end

        val weekMessages = input.messageTimestamps.filter { inWeek(it) }.sorted()
        val activeDays = weekMessages
            .map { dateKey(it) }
            .distinct()
            .size
        val weekQuiz = input.quizAttempts.filter { inWeek(it.createdAt) }
        val weekEvidence = input.evidence.filter { inWeek(it.createdAt) }
        val reviewCount = if (weekEvidence.isNotEmpty()) {
            weekEvidence.count { it.kind == MasteryEvidenceKind.REVIEW.id }
        } else {
            // 无证据数据时退化为「本周复习过的闪卡数」（近似）。
            input.flashcards.count { inWeek(it.lastReviewedAt) }
        }
        val newConcepts = input.concepts
            .filter { concept ->
                val created = if (concept.createdAt > 0) {
                    concept.createdAt
                } else {
                    concept.updatedAt
                }
                inWeek(created)
            }
            .sortedBy { it.mastery }
            .map { it.name }
            .take(8)
        val conqueredCount = input.wrongAnswers.count { inWeek(it.conqueredAt) }
        val wrongPending = input.wrongAnswers.count {
            val state = it.effectiveWrongState(now)
            state == WrongStates.PENDING || state == WrongStates.VARIANT
        }
        return WeeklyStats(
            weekStartKey = dateKey(start),
            weekEndKey = dateKey(end - DAY_MS),
            activeDays = activeDays,
            studyMinutesApprox = approxStudyMinutes(weekMessages),
            messageCount = weekMessages.size,
            quizTotal = weekQuiz.size,
            quizCorrect = weekQuiz.count { it.correct },
            reviewCount = reviewCount,
            newConcepts = newConcepts,
            conqueredCount = conqueredCount,
            wrongPending = wrongPending,
            forgettingRisks = forgettingRisks(input.concepts, now),
            streakDays = input.streakDays,
            xpGained = input.xpGained,
        )
    }

    /**
     * 时长近似：相邻消息间隔 ≤10 分钟视为同一学习段，
     * 每段时长 = 首尾跨度 + 2 分钟（读题/思考），单段封顶 90 分钟。
     */
    fun approxStudyMinutes(sortedTimestamps: List<Long>): Int {
        if (sortedTimestamps.isEmpty()) return 0
        var totalMinutes = 0.0
        var segmentStart = sortedTimestamps.first()
        var previous = sortedTimestamps.first()
        fun closeSegment() {
            val spanMinutes = (previous - segmentStart).toDouble() / 60_000.0
            totalMinutes += (spanMinutes + 2.0).coerceAtMost(90.0)
        }
        for (index in 1 until sortedTimestamps.size) {
            val at = sortedTimestamps[index]
            if (at - previous > 10 * 60_000L) {
                closeSegment()
                segmentStart = at
            }
            previous = at
        }
        closeSegment()
        return totalMinutes.toInt()
    }

    /**
     * 遗忘风险 Top：保留率沿用知识地图的估计式
     * exp(-天数 / (3 + 掌握度*21))，只看学过且有一定掌握的概念，
     * 保留率低或复习已到期的排前面。
     */
    fun forgettingRisks(
        concepts: List<ConceptEntity>,
        now: Long = System.currentTimeMillis(),
        limit: Int = 5,
    ): List<ForgettingRisk> =
        concepts.mapNotNull { concept ->
            val learnedAt = when {
                concept.lastReviewedAt > 0 -> concept.lastReviewedAt
                concept.updatedAt > 0 -> concept.updatedAt
                else -> return@mapNotNull null
            }
            if (concept.mastery < 0.15) return@mapNotNull null
            val days = ((now - learnedAt).coerceAtLeast(0) / DAY_MS).toInt()
            val retention = exp(-days / (3.0 + concept.mastery.coerceIn(0.0, 1.0) * 21.0))
            val overdue = concept.nextReviewAt in 1..now
            if (retention >= 0.65 && !overdue) return@mapNotNull null
            ForgettingRisk(
                concept = concept.name,
                mastery = concept.mastery,
                retention = retention,
                daysSinceLearned = days,
                overdue = overdue,
            )
        }
            .sortedWith(
                compareBy<ForgettingRisk> { it.retention }
                    .thenByDescending { it.daysSinceLearned },
            )
            .take(limit)

    // ---- 报告文本 ----

    fun buildReport(
        stats: WeeklyStats,
        modelComment: String? = null,
    ): WeeklyReportData {
        val headline = when {
            stats.messageCount == 0 && stats.quizTotal == 0 && stats.reviewCount == 0 ->
                "这周还没留下学习痕迹"
            stats.conqueredCount >= 3 -> "攻克 ${stats.conqueredCount} 道错题，势头很好"
            (stats.quizAccuracy ?: 0.0) >= 0.8 && stats.quizTotal >= 5 ->
                "答题正确率 ${(stats.quizAccuracy!! * 100).toInt()}%，掌握扎实"
            stats.activeDays >= 5 -> "活跃 ${stats.activeDays} 天，节奏稳定"
            stats.forgettingRisks.isNotEmpty() -> "有概念正在遗忘边缘，及时回访"
            else -> "稳步推进的一周"
        }
        val suggestions = buildSuggestions(stats)
        val body = buildString {
            append("# 学习周报（").append(stats.weekStartKey)
            append(" 至 ").append(stats.weekEndKey).append("）\n\n")
            append(headline).append("。\n\n")
            append("## 本周数据\n\n")
            append("- 活跃 ").append(stats.activeDays).append(" 天")
            if (stats.streakDays > 0) {
                append(" · 连续学习 ").append(stats.streakDays).append(" 天")
            }
            append("\n")
            append("- 学习时长约 ").append(stats.studyMinutesApprox)
            append(" 分钟（近似）· 消息 ").append(stats.messageCount).append(" 条\n")
            if (stats.quizTotal > 0) {
                append("- 答题 ").append(stats.quizCorrect).append("/")
                append(stats.quizTotal)
                stats.quizAccuracy?.let {
                    append("（正确率 ").append((it * 100).toInt()).append("%）")
                }
                append("\n")
            } else {
                append("- 本周没有答题记录\n")
            }
            append("- 复习 ").append(stats.reviewCount).append(" 次\n")
            if (stats.newConcepts.isNotEmpty()) {
                append("- 新概念 ").append(stats.newConcepts.size).append(" 个：")
                append(stats.newConcepts.joinToString("、")).append("\n")
            }
            append("- 攻克错题 ").append(stats.conqueredCount).append(" 道")
            if (stats.wrongPending > 0) {
                append(" · 仍有 ").append(stats.wrongPending).append(" 道待攻克")
            }
            append("\n")
            stats.xpGained?.takeIf { it > 0 }?.let {
                append("- 本周获得 ").append(it).append(" XP\n")
            }
            if (stats.forgettingRisks.isNotEmpty()) {
                append("\n## 遗忘风险\n\n")
                stats.forgettingRisks.forEach { risk ->
                    append("- ").append(risk.concept)
                    append("：预计保留 ").append((risk.retention * 100).toInt())
                    append("%，距上次学习 ").append(risk.daysSinceLearned).append(" 天")
                    if (risk.overdue) append("，复习已到期")
                    append("\n")
                }
            }
            if (suggestions.isNotEmpty()) {
                append("\n## 下周建议\n\n")
                suggestions.forEach { append("- ").append(it).append("\n") }
            }
        }
        return WeeklyReportData(
            stats = stats,
            headline = headline,
            bodyMarkdown = body.trim(),
            suggestions = suggestions,
            modelComment = modelComment,
        )
    }

    private fun buildSuggestions(stats: WeeklyStats): List<String> = buildList {
        stats.forgettingRisks.firstOrNull()?.let { risk ->
            add("先复习「${risk.concept}」，它预计只保留 ${(risk.retention * 100).toInt()}%。")
        }
        if (stats.wrongPending > 0) {
            add("错题本还有 ${stats.wrongPending} 道待攻克，用今日变式队列逐个拿下。")
        }
        val accuracy = stats.quizAccuracy
        if (accuracy != null && stats.quizTotal >= 4 && accuracy < 0.6) {
            add("答题正确率偏低，下周先回到概念讲解，少做新题多做变式验证。")
        }
        if (stats.activeDays in 1..2) {
            add("活跃天数偏少，把学习拆成每天 15 分钟的小段更容易坚持。")
        }
        if (stats.reviewCount == 0 && stats.messageCount > 0) {
            add("这周只学了新内容没复习，学完记得用闪卡巩固。")
        }
        if (isEmpty()) {
            add("节奏不错，下周可以挑战一个更难的主题，或用入门诊断测测新方向。")
        }
    }.take(4)

    /** 可选模型点评的提示词（调用方有 key 时才发）。 */
    fun modelCommentPrompt(stats: WeeklyStats): String = buildString {
        append("请根据下面这份本地统计的学习周报数据，写一段 120 字以内的中文点评：")
        append("先肯定具体进步，再指出一个最值得改进的点，最后给下周一个小目标。")
        append("不要编造数据里没有的内容。\n\n")
        append("周期：").append(stats.weekStartKey).append(" 至 ")
        append(stats.weekEndKey).append("\n")
        append("活跃 ").append(stats.activeDays).append(" 天，时长约 ")
        append(stats.studyMinutesApprox).append(" 分钟，答题 ")
        append(stats.quizCorrect).append("/").append(stats.quizTotal)
        append("，复习 ").append(stats.reviewCount).append(" 次，新概念 ")
        append(stats.newConcepts.size).append(" 个，攻克错题 ")
        append(stats.conqueredCount).append(" 道，待攻克 ")
        append(stats.wrongPending).append(" 道。")
        if (stats.forgettingRisks.isNotEmpty()) {
            append("遗忘风险最高：")
            append(stats.forgettingRisks.joinToString("、") { it.concept })
            append("。")
        }
    }

    // ---- 缓存编解码（weekly_reports.statsJson） ----

    fun statsToJson(stats: WeeklyStats): String = JSONObject().apply {
        put("weekStartKey", stats.weekStartKey)
        put("weekEndKey", stats.weekEndKey)
        put("activeDays", stats.activeDays)
        put("studyMinutesApprox", stats.studyMinutesApprox)
        put("messageCount", stats.messageCount)
        put("quizTotal", stats.quizTotal)
        put("quizCorrect", stats.quizCorrect)
        put("reviewCount", stats.reviewCount)
        put("newConcepts", JSONArray(stats.newConcepts))
        put("conqueredCount", stats.conqueredCount)
        put("wrongPending", stats.wrongPending)
        put("streakDays", stats.streakDays)
        stats.xpGained?.let { put("xpGained", it) }
        put(
            "forgettingRisks",
            JSONArray().apply {
                stats.forgettingRisks.forEach { risk ->
                    put(
                        JSONObject().apply {
                            put("concept", risk.concept)
                            put("mastery", risk.mastery)
                            put("retention", risk.retention)
                            put("daysSinceLearned", risk.daysSinceLearned)
                            put("overdue", risk.overdue)
                        },
                    )
                }
            },
        )
    }.toString()

    fun statsFromJson(json: String): WeeklyStats? {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val conceptsArray = root.optJSONArray("newConcepts")
        val risksArray = root.optJSONArray("forgettingRisks")
        return WeeklyStats(
            weekStartKey = root.optString("weekStartKey"),
            weekEndKey = root.optString("weekEndKey"),
            activeDays = root.optInt("activeDays"),
            studyMinutesApprox = root.optInt("studyMinutesApprox"),
            messageCount = root.optInt("messageCount"),
            quizTotal = root.optInt("quizTotal"),
            quizCorrect = root.optInt("quizCorrect"),
            reviewCount = root.optInt("reviewCount"),
            newConcepts = if (conceptsArray == null) {
                emptyList()
            } else {
                List(conceptsArray.length()) { conceptsArray.optString(it) }
                    .filter { it.isNotEmpty() }
            },
            conqueredCount = root.optInt("conqueredCount"),
            wrongPending = root.optInt("wrongPending"),
            forgettingRisks = if (risksArray == null) {
                emptyList()
            } else {
                buildList {
                    for (i in 0 until risksArray.length()) {
                        val obj = risksArray.optJSONObject(i) ?: continue
                        add(
                            ForgettingRisk(
                                concept = obj.optString("concept"),
                                mastery = obj.optDouble("mastery"),
                                retention = obj.optDouble("retention"),
                                daysSinceLearned = obj.optInt("daysSinceLearned"),
                                overdue = obj.optBoolean("overdue"),
                            ),
                        )
                    }
                }
            },
            streakDays = root.optInt("streakDays"),
            xpGained = if (root.has("xpGained")) root.optInt("xpGained") else null,
        )
    }

    /** 从缓存实体还原周报（正文与点评直接用存的，统计解码）。 */
    fun reportFromEntity(entity: WeeklyReportEntity): WeeklyReportData? {
        val stats = statsFromJson(entity.statsJson) ?: return null
        val rebuilt = buildReport(stats, entity.modelComment)
        return rebuilt.copy(bodyMarkdown = entity.reportText)
    }
}
