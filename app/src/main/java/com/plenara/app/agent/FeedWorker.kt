package com.plenara.app.agent

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.plenara.app.data.AppPreferences
import com.plenara.app.data.FEED_PERIODIC_MAX_HOURS
import com.plenara.app.data.FEED_PERIODIC_MIN_HOURS
import com.plenara.app.data.FeedCardEntity
import com.plenara.app.data.KeystoreCrypto
import com.plenara.app.data.PlenaraDao
import com.plenara.app.data.PlenaraDatabase
import com.plenara.app.data.ProviderProfile
import com.plenara.app.data.ProviderSettings
import com.plenara.app.data.SettingsStore
import com.plenara.app.data.modelList
import com.plenara.app.data.normalizeBaseUrl
import com.plenara.app.net.ChatClient
import com.plenara.app.net.ChatTurn
import com.plenara.app.net.ModelParams
import com.plenara.app.net.RequestOptions
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

/**
 * v0.19 动态周期后台生成：WorkManager 周期任务，静默地按 brief +
 * 本地学习数据现写新卡（复用 [FeedCards] 的提示词/解析/去重/口味，
 * 与动态页手动/打开刷新同一套纯逻辑）。
 *
 * 边界：
 * - 只在 `feedPeriodicEnabled` 开、模型已配置、且距上次成功生成
 *   足够久时才真正调模型；否则成功 no-op（不报错、不通知）。
 * - 约束：有网络 + 电量不低；不要求充电/空闲（否则很难跑到）。
 * - 失败（网络/模型/解析不出卡）走 WorkManager 指数退避重试，
 *   重试有上限，超限后静默等下一个周期，绝不伪造卡片。
 * - 与已有卡（含软删）去重；全部重复时只更新生成时间戳防空转。
 * - 不发通知、不挂前台服务：新卡只体现在动态页角标。
 *
 * 接线（协调者）：应用启动与设置开关/间隔变化时调用
 * [FeedPeriodic.schedule]（内部按偏好决定排程或取消）。
 */
object FeedPeriodic {

    const val UNIQUE_WORK_NAME = "feed-periodic-generate"
    const val TAG = "feed-periodic"

    /** 失败重试上限（runAttemptCount 达到后等下一个周期）。 */
    const val MAX_RETRIES = 3

    /** 退避基数（指数退避）。 */
    const val BACKOFF_MINUTES = 30L

    fun clampHours(hours: Int): Int = hours.coerceIn(
        FEED_PERIODIC_MIN_HOURS, FEED_PERIODIC_MAX_HOURS,
    )

    enum class Decision { RUN, SKIP_DISABLED, SKIP_NO_MODEL, SKIP_FRESH }

    /**
     * 纯决策：是否值得在这一周期真正调模型。距上次成功生成不足
     * 间隔的 3/4 时跳过——打开动态页/手动刷新刚生成过，后台不
     * 重复花钱；从未生成（lastGeneratedAt=0）则跑。
     */
    fun decide(
        enabled: Boolean,
        modelConfigured: Boolean,
        lastGeneratedAt: Long,
        now: Long,
        intervalHours: Int,
    ): Decision {
        if (!enabled) return Decision.SKIP_DISABLED
        if (!modelConfigured) return Decision.SKIP_NO_MODEL
        if (lastGeneratedAt > 0L) {
            val intervalMs = clampHours(intervalHours) * 3_600_000L
            if (now - lastGeneratedAt < intervalMs * 3 / 4) {
                return Decision.SKIP_FRESH
            }
        }
        return Decision.RUN
    }

    /** 纯逻辑：这次失败是否还值得退避重试。 */
    fun shouldRetry(runAttemptCount: Int): Boolean =
        runAttemptCount < MAX_RETRIES

    /** 周期请求：网络 + 电量不低，指数退避。 */
    fun buildRequest(intervalHours: Int): PeriodicWorkRequest =
        PeriodicWorkRequestBuilder<FeedWorker>(
            clampHours(intervalHours).toLong(), TimeUnit.HOURS,
        )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true)
                    .build(),
            )
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                BACKOFF_MINUTES, TimeUnit.MINUTES,
            )
            .addTag(TAG)
            .build()

    /**
     * 按偏好排程或取消（唯一周期任务，UPDATE 策略：间隔变化时
     * 更新规格、已排的周期不重置到立刻执行）。启动时与设置变化
     * 时都可安全重复调用。
     */
    fun schedule(context: Context, prefs: AppPreferences) {
        schedule(context, prefs.feedPeriodicEnabled, prefs.feedPeriodicHours)
    }

    fun schedule(context: Context, enabled: Boolean, intervalHours: Int) {
        val manager = WorkManager.getInstance(context.applicationContext)
        if (!enabled) {
            manager.cancelUniqueWork(UNIQUE_WORK_NAME)
            return
        }
        manager.enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            buildRequest(intervalHours),
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(UNIQUE_WORK_NAME)
    }
}

class FeedWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            generateOnce()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Honest failure: backoff-retry a bounded number of
            // times, then no-op until the next period. Never fake
            // cards, never notify.
            if (FeedPeriodic.shouldRetry(runAttemptCount)) {
                Result.retry()
            } else {
                Result.success()
            }
        }
    }

    private suspend fun generateOnce(): Result {
        val store = SettingsStore(applicationContext)
        val prefs = store.currentPrefs()
        val profile = prefs.activeProfile()
        val key = profile?.let { usableKey(it) }
        val model = profile?.modelList()?.firstOrNull().orEmpty()
        val modelConfigured = profile != null &&
            profile.baseUrl.isNotBlank() && model.isNotBlank() &&
            !key.isNullOrBlank()
        val now = System.currentTimeMillis()
        val decision = FeedPeriodic.decide(
            enabled = prefs.feedPeriodicEnabled,
            modelConfigured = modelConfigured,
            lastGeneratedAt = prefs.feedLastGeneratedAt,
            now = now,
            intervalHours = prefs.feedPeriodicHours,
        )
        if (decision != FeedPeriodic.Decision.RUN ||
            profile == null || key.isNullOrBlank()
        ) {
            return Result.success()
        }

        val dao = PlenaraDatabase.get(applicationContext).dao()
        val allFeed = dao.allFeedOnce()
        val pastTitles = allFeed.map { it.title }
        val pastTopicTypes = allFeed.map { it.topic to it.type }
        val taste = FeedCards.tasteSummary(
            allFeed.map { card ->
                FeedTasteSignal(
                    type = card.type,
                    topic = card.topic,
                    title = card.title,
                    loved = card.loved,
                    discussed = card.discussed,
                    deleted = card.deletedAt > 0L,
                )
            },
        )
        val prompt = FeedCards.buildGenerationPrompt(
            buildContext(dao, prefs, now, taste, pastTitles),
        )
        val raw = ChatClient().streamCompletion(
            settings = ProviderSettings(
                baseUrl = normalizeBaseUrl(profile.baseUrl),
                model = model,
                apiKey = key,
            ),
            turns = listOf(ChatTurn(role = "user", content = prompt)),
            params = ModelParams(
                temperature = prefs.temperature.toDouble(),
                topP = prefs.topP.toDouble(),
                maxTokens = prefs.maxTokens,
                streaming = false,
                // Background generation never needs thinking mode.
                thinkingEnabled = if (DeepSeek.isDeepSeek(profile.baseUrl)) {
                    false
                } else {
                    null
                },
            ),
            options = RequestOptions(
                headers = profile.customHeaders
                    .filter { it.name.isNotBlank() }
                    .map { it.name.trim() to it.value },
                extraBodyJson = profile.advanced.extraBodyJson,
                connectTimeoutSec = profile.advanced.connectTimeoutSec,
                readTimeoutSec = profile.advanced.readTimeoutSec,
                retryCount = profile.advanced.retryCount,
                queueEnabled = profile.advanced.queueEnabled,
                maxConcurrency = profile.advanced.maxConcurrency,
                minIntervalMs = profile.advanced.minIntervalMs,
            ),
        ) { }.text.trim()

        val parsed = FeedCards.parseCards(raw)
        if (parsed.isEmpty()) {
            // Unparsable output is a failure, not a card: retry
            // with backoff, then wait for the next period.
            return if (FeedPeriodic.shouldRetry(runAttemptCount)) {
                Result.retry()
            } else {
                Result.success()
            }
        }
        val deduped = FeedCards.dedupe(parsed, pastTitles, pastTopicTypes)
        deduped.forEachIndexed { index, draft ->
            dao.insertFeedCard(
                FeedCardEntity(
                    type = draft.type,
                    title = draft.title,
                    body = draft.body,
                    topic = draft.topic,
                    why = draft.why,
                    actionPrompt = draft.actionPrompt,
                    source = draft.source,
                    createdAt = now + (deduped.size - index),
                ),
            )
        }
        // Stamp even when every card was a duplicate: the attempt
        // succeeded, and re-asking next period would only repeat it.
        store.update { it.copy(feedLastGeneratedAt = now) }
        return Result.success()
    }

    /**
     * First usable plaintext key: key-pool entries (when enabled)
     * before the main key, mirroring the ViewModel's key choice
     * without rotation bookkeeping (background work stays minimal).
     */
    private fun usableKey(profile: ProviderProfile): String? {
        if (profile.advanced.keyPoolEnabled) {
            profile.keyPool.forEach { entry ->
                decrypt(entry.encryptedKey)?.let { return it }
            }
        }
        return decrypt(profile.encryptedKey)
    }

    private fun decrypt(encrypted: String): String? =
        encrypted.takeIf { it.isNotBlank() }
            ?.let { KeystoreCrypto.decrypt(it) }
            ?.takeIf { it.isNotBlank() }

    /**
     * Same context snapshot the ViewModel builds for foreground
     * generation (DAO reads only, trash excluded), duplicated here
     * because the ViewModel's builder is private and a worker must
     * not depend on UI state.
     */
    private suspend fun buildContext(
        dao: PlenaraDao,
        prefs: AppPreferences,
        now: Long,
        taste: String,
        pastTitles: List<String>,
    ): FeedContext {
        val dateFormat = SimpleDateFormat("M月d日", Locale.CHINA)
        val allConcepts = dao.allConceptsOnce()
        val dueCards = dao.allCardsOnce()
            .filter { it.deletedAt == 0L && it.nextReviewAt <= now }
            .sortedBy { it.nextReviewAt }
        val dueConcepts = allConcepts.filter { it.nextReviewAt in 1..now }
        return FeedContext(
            brief = prefs.feedBrief,
            profileLines = listOf(
                "回复语言：${prefs.replyLanguage}",
                "篇幅偏好：${prefs.replyLength}",
            ),
            memoryLines = dao.allLongMemoryOnce().take(8).map { it.text },
            goalLines = dao.allGoalsOnce()
                .filter { !it.archived }
                .take(5)
                .map { goal ->
                    buildString {
                        append(goal.title)
                        if (goal.deadlineAt > 0L) {
                            append(
                                "（截止 " +
                                    dateFormat.format(Date(goal.deadlineAt)) +
                                    "）",
                            )
                        }
                        append("，每天 ${goal.dailyMinutes} 分钟")
                    }
                },
            conceptLines = allConcepts
                .sortedBy { it.mastery }
                .take(10)
                .map { concept ->
                    buildString {
                        append(concept.name)
                        append(" 掌握度 ${(concept.mastery * 100).toInt()}%")
                        concept.misconception?.takeIf { it.isNotBlank() }
                            ?.let { append("，误解：${it.take(60)}") }
                    }
                },
            wrongLines = dao.allWrongOnce()
                .filter { it.deletedAt == 0L && !it.mastered }
                .take(6)
                .map { wrong ->
                    buildString {
                        wrong.concept?.takeIf { it.isNotBlank() }
                            ?.let { append("[$it] ") }
                        append(wrong.question.take(100))
                    }
                },
            dueLines = buildList {
                dueCards.take(6).forEach { add("闪卡：${it.front.take(80)}") }
                dueConcepts.take(6).forEach { add("概念：${it.name}") }
            },
            recentLines = dao.allSessionsOnce()
                .filter { it.deletedAt == 0L }
                .sortedByDescending { it.updatedAt }
                .take(6)
                .map { it.title },
            taste = taste,
            pastTitles = pastTitles,
        )
    }
}
